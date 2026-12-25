package com.runningcity.report;

import com.runningcity.report.repository.RunSessionStats;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 집계 결과를 응답 값으로 바꾸는 규칙이, 세션을 하나씩 더하던 이전 루프와 같은지 확인한다.
 * 이전 루프: total=0에서 더함, max=Math.max(0, ..), avg=페이스 합/세션 수, ENTRY 개수.
 * bestPace만 이전 루프와 다르다: 이전에는 항상 0이었고, 지금은 가장 빠른 페이스다.
 */
class RunSessionStatsTest {

    @Test
    @DisplayName("세션이 없으면 모든 값이 0이다")
    void empty() {
        RunSessionStats stats = new RunSessionStats(null, null, null, null, 0L, 0L, null);

        assertThat(stats.totalDist()).isZero();
        assertThat(stats.maxDist()).isZero();
        assertThat(stats.avgPace()).isZero();
        assertThat(stats.bestPace()).isZero();
        assertThat(stats.totalEntryCnt()).isZero();
    }

    @Test
    @DisplayName("평균 페이스는 정수 페이스의 합을 세션 수로 나눈 실수다")
    void averagePaceIsSumDividedByCount() {
        // 페이스 300, 301, 302 → 903 / 3 = 301.0, 페이스 300, 301 → 601 / 2 = 300.5
        assertThat(new RunSessionStats(10.0, 5.0, 903L, 300, 3L, 3L, 1L).avgPace()).isEqualTo(301.0);
        assertThat(new RunSessionStats(10.0, 5.0, 601L, 300, 2L, 2L, 0L).avgPace()).isEqualTo(300.5);
    }

    @Test
    @DisplayName("bestPace는 가장 빠른 페이스다. 페이스가 있는 세션이 없으면 0")
    void bestPaceIsFastestPace() {
        assertThat(new RunSessionStats(10.0, 5.0, 600L, 280, 2L, 2L, 0L).bestPace()).isEqualTo(280.0);
        assertThat(new RunSessionStats(10.0, 5.0, 0L, null, 2L, 2L, 0L).bestPace()).isZero();
    }

    @Test
    @DisplayName("최대 거리는 0보다 작아지지 않는다")
    void maxDistanceIsNeverNegative() {
        assertThat(new RunSessionStats(-3.0, -3.0, 300L, 300, 1L, 1L, 0L).maxDist()).isZero();
        assertThat(new RunSessionStats(12.5, 7.5, 300L, 300, 2L, 2L, 2L).maxDist()).isEqualTo(7.5);
    }
}
