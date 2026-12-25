package com.runningcity.mission;

import com.runningcity.mission.dto.DailyMissionResponse;
import com.runningcity.mission.service.DailyMissionService;
import com.runningcity.support.MutableClock;
import com.runningcity.support.PostgresIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

import java.sql.Timestamp;
import java.time.ZoneId;
import java.time.ZonedDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * "오늘"은 서울 자정으로 끊는다. 자정 직전·직후·요청 도중 자정이 지나는 경우를 확인한다.
 */
@Import({DailyMissionService.class, DailyMissionMidnightTest.ClockTestConfig.class})
class DailyMissionMidnightTest extends PostgresIntegrationTest {

    private static final ZoneId SEOUL = ZoneId.of("Asia/Seoul");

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

    private static ZonedDateTime seoul(int day, int hour, int minute, int second, int nano) {
        return ZonedDateTime.of(2026, 3, day, hour, minute, second, nano, SEOUL);
    }

    private void session(long userId, ZonedDateTime start, ZonedDateTime end, double distance) {
        jdbc.update("""
                INSERT INTO run_session (user_id, type, device_type, start_time, end_time,
                                         total_steps, total_distance, total_calories, avg_heart_rate,
                                         duration, avg_cadence, avg_pace, elevation,
                                         cadence_records, heart_rate_records)
                VALUES (?, 'NORMAL', 'PHONE', ?, ?, 1000, ?, 50, 130, 3600, 160, 300, 10, '[]'::jsonb, '[]'::jsonb)
                """, userId, Timestamp.from(start.toInstant()), Timestamp.from(end.toInstant()), distance);
    }

    @Test
    @DisplayName("자정 1밀리초 전과 자정 정각의 요청은 서로 다른 날짜의 미션 두 행을 만든다")
    void requestsAroundMidnightCreateOneMissionPerDay() {
        long user = newUser(1);

        clock.set(seoul(10, 23, 59, 59, 999_000_000));
        DailyMissionResponse before = dailyMissionService.getTodayMission(user);
        DailyMissionResponse beforeAgain = dailyMissionService.getTodayMission(user);

        clock.set(seoul(11, 0, 0, 0, 0));
        DailyMissionResponse after = dailyMissionService.getTodayMission(user);

        assertThat(beforeAgain.getMissionId()).isEqualTo(before.getMissionId());
        assertThat(after.getMissionId()).isNotEqualTo(before.getMissionId());
        assertThat(before.getMissionDate().toInstant()).isEqualTo(seoul(10, 0, 0, 0, 0).toInstant());
        assertThat(after.getMissionDate().toInstant()).isEqualTo(seoul(11, 0, 0, 0, 0).toInstant());
        Integer rows = jdbc.queryForObject("SELECT count(*) FROM daily_mission WHERE user_id = ?", Integer.class, user);
        assertThat(rows).isEqualTo(2);
    }

    @Test
    @DisplayName("자정을 걸친 달리기는 시작한 날의 거리로만 잡힌다")
    void runAcrossMidnightCountsForTheDayItStarted() {
        long user = newUser(1);
        session(user, seoul(10, 23, 50, 0, 0), seoul(11, 0, 10, 0, 0), 6000.0);
        session(user, seoul(11, 0, 0, 0, 0), seoul(11, 0, 20, 0, 0), 1500.0); // 자정 정각에 시작: 다음 날

        clock.set(seoul(10, 23, 59, 0, 0));
        DailyMissionResponse day10 = dailyMissionService.getTodayMission(user);
        clock.set(seoul(11, 0, 30, 0, 0));
        DailyMissionResponse day11 = dailyMissionService.getTodayMission(user);

        assertThat(day10.getCurrentKm()).isEqualTo(6.0);
        assertThat(day10.isCompleted()).isTrue();
        assertThat(day11.getCurrentKm()).isEqualTo(1.5);
        assertThat(day11.isCompleted()).isFalse();
    }

    @Test
    @DisplayName("요청을 처리하는 도중 자정이 지나도 그 요청은 시작한 날의 거리만 센다")
    void requestStraddlingMidnightUsesOneDay() {
        long user = newUser(1);
        session(user, seoul(10, 9, 0, 0, 0), seoul(10, 9, 30, 0, 0), 2000.0);
        session(user, seoul(11, 0, 0, 0, 0), seoul(11, 0, 0, 0, 500_000_000), 3000.0); // 다음 날 기록

        clock.set(seoul(10, 23, 59, 59, 999_000_000));
        // 첫 시각 읽기는 10일, 그 뒤로는 11일이 된다.
        clock.thenReturn(seoul(10, 23, 59, 59, 999_000_000), seoul(11, 0, 0, 0, 1_000_000));
        DailyMissionResponse response = dailyMissionService.getTodayMission(user);

        assertThat(response.getMissionDate().toInstant()).isEqualTo(seoul(10, 0, 0, 0, 0).toInstant());
        assertThat(response.getCurrentKm()).isEqualTo(2.0);
    }

    @Test
    @DisplayName("어제 달성하고 받지 않은 보상은 자정이 지나면 받을 수 없다 (오늘 미션만 조회한다)")
    void yesterdaysRewardCannotBeClaimedAfterMidnight() {
        long user = newUser(1);
        session(user, seoul(10, 20, 0, 0, 0), seoul(10, 21, 0, 0, 0), 6000.0);

        clock.set(seoul(10, 23, 59, 0, 0));
        assertThat(dailyMissionService.getTodayMission(user).isCompleted()).isTrue();

        clock.set(seoul(11, 0, 0, 1, 0));
        assertThatThrownBy(() -> dailyMissionService.claimToday(user))
                .isInstanceOf(IllegalArgumentException.class);
        Long exp = jdbc.queryForObject("SELECT total_exp FROM users WHERE user_id = ?", Long.class, user);
        assertThat(exp).isZero();
    }
}
