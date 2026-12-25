package com.runningcity.mission;

import com.runningcity.mission.dto.WeeklyMissionResponse;
import com.runningcity.mission.service.WeeklyMissionService;
import com.runningcity.support.MutableClock;
import com.runningcity.support.PostgresIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 주간 미션도 일일 미션과 같은 모양이다: "없으면 만든다", 읽어 온 값으로 수령을 판단한다.
 * 일주일 중 5일을 달성한 사용자의 주간 보상은 경험치 5×150 + 5×100 = 1250이다.
 */
@Import({WeeklyMissionService.class, WeeklyMissionConcurrencyTest.ClockTestConfig.class})
class WeeklyMissionConcurrencyTest extends PostgresIntegrationTest {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

    @TestConfiguration
    static class ClockTestConfig {
        @Bean
        MutableClock clock() {
            return new MutableClock(); // 시각을 따로 정하지 않으면 실제 현재 시각이다
        }
    }

    @Autowired
    WeeklyMissionService weeklyMissionService;
    @Autowired
    MutableClock clock;

    private ZonedDateTime weekStart() {
        return ZonedDateTime.ofInstant(clock.instant(), SEOUL)
                .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                .toLocalDate().atStartOfDay(SEOUL);
    }

    /** 이번 주 월~금 일일 미션을 달성한 사용자 */
    private long userWithFiveCompletedDays() {
        long user = newUser(1);
        for (int day = 0; day < 5; day++) {
            jdbc.update("""
                    INSERT INTO daily_mission (user_id, created_at, target_km, current_km, completed, claimed, updated_at)
                    VALUES (?, ?, 5, 6, true, false, now())
                    """, user, Timestamp.from(weekStart().plusDays(day).toInstant()));
        }
        return user;
    }

    private long exp(long user) {
        return jdbc.queryForObject("SELECT total_exp FROM users WHERE user_id = ?", Long.class, user);
    }

    private boolean claimed(long user) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT claimed FROM weekly_mission WHERE user_id = ?", Boolean.class, user));
    }

    /** 작업들을 같은 순간에 시작시키고 [성공 수, 거절(IllegalArgumentException) 수, 그 밖의 실패 수]를 돌려준다. */
    private int[] runTogether(List<Callable<Void>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Void>> futures = new ArrayList<>();
        for (Callable<Void> task : tasks) {
            futures.add(pool.submit(() -> {
                start.await();
                return task.call();
            }));
        }
        start.countDown();
        int ok = 0, rejected = 0, failed = 0;
        for (Future<Void> f : futures) {
            try {
                f.get(30, TimeUnit.SECONDS);
                ok++;
            } catch (ExecutionException e) {
                if (e.getCause() instanceof IllegalArgumentException) rejected++;
                else failed++;
            }
        }
        pool.shutdown();
        return new int[]{ok, rejected, failed};
    }

    @Test
    @DisplayName("첫 조회 16건이 동시에 와도 모두 성공하고 주간 미션 행은 하나다 (사용자 10명 반복)")
    void concurrentFirstRequestsCreateExactlyOneMission() throws Exception {
        int usersWithFailure = 0;
        for (int round = 0; round < 10; round++) {
            long user = newUser(1);
            List<Callable<Void>> tasks = new ArrayList<>();
            for (int i = 0; i < 16; i++) {
                tasks.add(() -> {
                    weeklyMissionService.getThisWeek(user);
                    return null;
                });
            }
            int[] result = runTogether(tasks);
            if (result[0] != 16) usersWithFailure++;

            Integer rows = jdbc.queryForObject("SELECT count(*) FROM weekly_mission WHERE user_id = ?", Integer.class, user);
            assertThat(rows).isEqualTo(1);
        }
        assertThat(usersWithFailure).as("조회가 하나라도 실패한 사용자 수").isZero();
    }

    @Test
    @DisplayName("주간 보상 수령 8건이 동시에 와도 한 번만 적립된다 (사용자 20명 반복)")
    void concurrentClaimsRewardOnce() throws Exception {
        int usersRewardedWrong = 0;
        for (int round = 0; round < 20; round++) {
            long user = userWithFiveCompletedDays();
            WeeklyMissionResponse before = weeklyMissionService.getThisWeek(user);
            assertThat(before.isCompleted()).isTrue();

            List<Callable<Void>> tasks = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                tasks.add(() -> {
                    weeklyMissionService.claimThisWeek(user);
                    return null;
                });
            }
            int[] result = runTogether(tasks);

            if (exp(user) != 1250 || result[0] != 1 || result[2] != 0) usersRewardedWrong++;
            assertThat(claimed(user)).isTrue();
        }
        assertThat(usersRewardedWrong).as("보상이 한 번이 아니게 적립된 사용자 수").isZero();
    }

    @Test
    @DisplayName("달성 일수가 갱신되는 조회와 주간 수령이 동시에 와도 받음 표시가 지워지지 않는다 (사용자 30명 반복)")
    void concurrentReadDoesNotEraseClaim() throws Exception {
        int usersWithErasedClaim = 0;
        for (int round = 0; round < 30; round++) {
            long user = userWithFiveCompletedDays();
            weeklyMissionService.getThisWeek(user);
            // 저장된 달성 일수를 옛 값으로 돌려 둔다. 조회가 값을 고쳐 쓰는 순간(그날 처음 달성한 직후)에만 덮어쓰기가 생긴다.
            jdbc.update("UPDATE weekly_mission SET completed_days = 4 WHERE user_id = ?", user);

            List<Callable<Void>> tasks = new ArrayList<>();
            tasks.add(() -> {
                weeklyMissionService.claimThisWeek(user);
                return null;
            });
            for (int i = 0; i < 8; i++) {
                tasks.add(() -> {
                    weeklyMissionService.getThisWeek(user);
                    return null;
                });
            }
            assertThat(runTogether(tasks)[0]).isEqualTo(9);

            if (!claimed(user)) usersWithErasedClaim++;
        }
        assertThat(usersWithErasedClaim).as("받음 표시가 지워진 사용자 수").isZero();
    }

    @Test
    @DisplayName("요청 도중 월요일 자정이 지나도 그 요청은 시작한 주의 달성 일수만 센다")
    void requestStraddlingWeekBoundaryUsesOneWeek() {
        long user = newUser(1);
        ZonedDateTime monday = ZonedDateTime.of(2026, 3, 9, 0, 0, 0, 0, SEOUL); // 월요일
        ZonedDateTime nextMonday = monday.plusWeeks(1);
        // 이번 주 2일, 다음 주 3일 달성
        for (ZonedDateTime day : List.of(monday, monday.plusDays(1),
                nextMonday, nextMonday.plusDays(1), nextMonday.plusDays(2))) {
            jdbc.update("""
                    INSERT INTO daily_mission (user_id, created_at, target_km, current_km, completed, claimed, updated_at)
                    VALUES (?, ?, 5, 6, true, false, now())
                    """, user, Timestamp.from(day.toInstant()));
        }

        clock.set(nextMonday.minusNanos(1_000_000));
        clock.thenReturn(nextMonday.minusNanos(1_000_000), nextMonday.plusNanos(1_000_000));
        WeeklyMissionResponse response = weeklyMissionService.getThisWeek(user);
        clock.set(ZonedDateTime.now(SEOUL));

        assertThat(response.getWeekStart().toInstant()).isEqualTo(monday.toInstant());
        assertThat(response.getCompletedDays()).isEqualTo(2);
    }
}
