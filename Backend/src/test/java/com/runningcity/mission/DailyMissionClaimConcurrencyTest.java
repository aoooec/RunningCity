package com.runningcity.mission;

import com.runningcity.mission.service.DailyMissionService;
import com.runningcity.support.MutableClock;
import com.runningcity.support.PostgresIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

import java.sql.Timestamp;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 보상 수령은 "받지 않았으면 적립하고 받음으로 표시"한다.
 * (1) 수령 요청이 동시에 오면 둘 다 "받지 않음"을 보고 두 번 적립할 수 있고,
 * (2) 같은 때 들어온 미션 조회가 행 전체를 다시 쓰면 "받음" 표시가 지워질 수 있다.
 * 6km를 뛴 사용자의 보상은 경험치 60, 크레딧 3이다.
 */
@Import({DailyMissionService.class, DailyMissionClaimConcurrencyTest.ClockTestConfig.class})
class DailyMissionClaimConcurrencyTest extends PostgresIntegrationTest {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");
    private static final ZonedDateTime NOON = ZonedDateTime.of(2026, 3, 10, 12, 0, 0, 0, SEOUL);

    @TestConfiguration
    static class ClockTestConfig {
        @Bean
        MutableClock clock() {
            return new MutableClock();
        }
    }

    @Autowired
    DailyMissionService dailyMissionService;
    @Autowired
    MutableClock clock;

    @BeforeEach
    void fixTime() {
        clock.set(NOON);
    }

    /** 오늘 6km를 뛰어 미션을 달성한 사용자 */
    private long userWithCompletedMission() {
        long user = newUser(1);
        jdbc.update("""
                INSERT INTO run_session (user_id, type, device_type, start_time, end_time,
                                         total_steps, total_distance, total_calories, avg_heart_rate,
                                         duration, avg_cadence, avg_pace, elevation,
                                         cadence_records, heart_rate_records)
                VALUES (?, 'NORMAL', 'PHONE', ?, ?, 1000, 6000.0, 50, 130, 3600, 160, 300, 10, '[]'::jsonb, '[]'::jsonb)
                """, user, Timestamp.from(NOON.minusHours(3).toInstant()), Timestamp.from(NOON.minusHours(2).toInstant()));
        assertThat(dailyMissionService.getTodayMission(user).isCompleted()).isTrue();
        return user;
    }

    private long exp(long user) {
        return jdbc.queryForObject("SELECT total_exp FROM users WHERE user_id = ?", Long.class, user);
    }

    private boolean claimed(long user) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT claimed FROM daily_mission WHERE user_id = ?", Boolean.class, user));
    }

    /** 작업들을 같은 순간에 시작시키고, 성공한 작업 수를 돌려준다. */
    private int runTogether(List<Callable<Void>> tasks) throws Exception {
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
        int succeeded = 0;
        for (Future<Void> f : futures) {
            try {
                f.get(30, TimeUnit.SECONDS);
                succeeded++;
            } catch (java.util.concurrent.ExecutionException e) {
                // 이미 받은 보상이라는 거절은 정상이다. 그 밖의 예외는 실패로 본다.
                assertThat(e.getCause()).isInstanceOf(IllegalArgumentException.class);
            }
        }
        pool.shutdown();
        return succeeded;
    }

    @Test
    @DisplayName("수령 요청 8건이 동시에 와도 보상은 한 번만 적립된다 (사용자 20명 반복)")
    void concurrentClaimsRewardOnce() throws Exception {
        int usersRewardedMoreThanOnce = 0;
        for (int round = 0; round < 20; round++) {
            long user = userWithCompletedMission();
            List<Callable<Void>> tasks = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                tasks.add(() -> {
                    dailyMissionService.claimToday(user);
                    return null;
                });
            }
            int succeeded = runTogether(tasks);

            if (exp(user) != 60 || succeeded != 1) usersRewardedMoreThanOnce++;
            assertThat(claimed(user)).isTrue();
        }
        assertThat(usersRewardedMoreThanOnce).as("보상이 한 번이 아니게 적립된 사용자 수").isZero();
    }

    @Test
    @DisplayName("수령과 미션 조회가 동시에 와도 받음 표시가 지워지지 않는다 (사용자 30명 반복)")
    void concurrentReadDoesNotEraseClaim() throws Exception {
        int usersWithErasedClaim = 0;
        for (int round = 0; round < 30; round++) {
            long user = userWithCompletedMission();
            List<Callable<Void>> tasks = new ArrayList<>();
            tasks.add(() -> {
                dailyMissionService.claimToday(user);
                return null;
            });
            for (int i = 0; i < 8; i++) {
                tasks.add(() -> {
                    dailyMissionService.getTodayMission(user);
                    return null;
                });
            }
            assertThat(runTogether(tasks)).isEqualTo(9);

            if (!claimed(user)) usersWithErasedClaim++;
        }
        assertThat(usersWithErasedClaim).as("받음 표시가 지워진 사용자 수").isZero();
    }
}
