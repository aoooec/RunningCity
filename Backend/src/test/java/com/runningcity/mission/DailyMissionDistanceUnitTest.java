package com.runningcity.mission;

import com.runningcity.mission.dto.DailyMissionResponse;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * run_session.total_distance는 미터다(리포트는 1000으로 나눠 km로 보여 준다).
 * 일일 미션의 목표는 km이므로 미터 합계를 km로 바꿔서 비교해야 한다. 기본 목표는 5km.
 */
@Import({DailyMissionService.class, DailyMissionDistanceUnitTest.ClockTestConfig.class})
class DailyMissionDistanceUnitTest extends PostgresIntegrationTest {

    private static final ZonedDateTime NOON = ZonedDateTime.of(2026, 3, 10, 12, 0, 0, 0, ZoneId.of("Asia/Seoul"));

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

    private void runToday(long user, double meters) {
        jdbc.update("""
                INSERT INTO run_session (user_id, type, device_type, start_time, end_time,
                                         total_steps, total_distance, total_calories, avg_heart_rate,
                                         duration, avg_cadence, avg_pace, elevation,
                                         cadence_records, heart_rate_records)
                VALUES (?, 'NORMAL', 'PHONE', ?, ?, 1000, ?, 50, 130, 3600, 160, 300, 10, '[]'::jsonb, '[]'::jsonb)
                """, user, Timestamp.from(NOON.minusHours(3).toInstant()), Timestamp.from(NOON.minusHours(2).toInstant()), meters);
    }

    @Test
    @DisplayName("3000m를 뛰면 3km로 잡히고 5km 목표는 달성 전이다")
    void threeThousandMetersIsThreeKm() {
        long user = newUser(1);
        runToday(user, 3000.0);

        DailyMissionResponse mission = dailyMissionService.getTodayMission(user);

        assertThat(mission.getCurrentKm()).isEqualTo(3.0);
        assertThat(mission.isCompleted()).isFalse();
        assertThat(mission.getProgressPercent()).isEqualTo(60);
        assertThatThrownBy(() -> dailyMissionService.claimToday(user)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("6000m를 뛰면 달성이고 보상은 경험치 60, 크레딧 3이다")
    void sixThousandMetersCompletesAndRewardsByKm() {
        long user = newUser(1);
        runToday(user, 6000.0);

        assertThat(dailyMissionService.getTodayMission(user).isCompleted()).isTrue();
        dailyMissionService.claimToday(user);

        assertThat(jdbc.queryForObject("SELECT total_exp FROM users WHERE user_id = ?", Long.class, user)).isEqualTo(60);
        assertThat(jdbc.queryForObject("SELECT total_credit FROM users WHERE user_id = ?", Long.class, user)).isEqualTo(3);
    }
}
