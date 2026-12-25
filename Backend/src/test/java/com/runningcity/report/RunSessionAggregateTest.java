package com.runningcity.report;

import com.runningcity.report.repository.RunSessionRepository;
import com.runningcity.report.repository.RunSessionStats;
import com.runningcity.report.repository.RunSessionStatsRow;
import com.runningcity.run.entity.RunSession;
import com.runningcity.support.PostgresIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** SQL 집계가, 종료 세션을 전부 읽어 자바에서 더하던 이전 계산과 같은 값을 내는지 확인한다. */
class RunSessionAggregateTest extends PostgresIntegrationTest {

    @Autowired
    RunSessionRepository runSessionRepository;

    /** 이전 구현: 종료 세션 엔티티를 하나씩 더한다. */
    private double[] legacyLoop(long userId) {
        List<RunSession> sessions = runSessionRepository.findAll().stream()
                .filter(s -> s.getUserId().equals(userId) && s.getEndTime() != null)
                .toList();
        double totalDist = 0, maxDist = 0, avgPace = 0, bestPace = 0;
        boolean hasPace = false;
        long entry = 0;
        for (RunSession s : sessions) {
            totalDist += s.getTotalDistance();
            maxDist = Math.max(maxDist, s.getTotalDistance());
            avgPace += s.getAvgPace();
            // 이전 루프는 0에서 시작해 Math.min을 해서 항상 0이었다. 여기서는 의도한 값(가장 빠른 페이스)을 기대값으로 둔다.
            if (s.getAvgPace() > 0) {
                bestPace = hasPace ? Math.min(s.getAvgPace(), bestPace) : s.getAvgPace();
                hasPace = true;
            }
            entry += "ENTRY".equals(s.getType()) ? 1 : 0;
        }
        if (!sessions.isEmpty()) avgPace /= sessions.size();
        return new double[]{totalDist, maxDist, avgPace, bestPace, entry};
    }

    private void assertSameAsLegacy(RunSessionStats stats, long userId) {
        double[] legacy = legacyLoop(userId);
        // 합계는 더하는 순서에 따라 마지막 자릿수가 달라질 수 있어 상대오차로 비교한다.
        assertThat(stats.totalDist()).isCloseTo(legacy[0], within(Math.abs(legacy[0]) * 1e-12 + 1e-12));
        assertThat(stats.maxDist()).isEqualTo(legacy[1]);
        assertThat(stats.avgPace()).isEqualTo(legacy[2]);
        assertThat(stats.bestPace()).isEqualTo(legacy[3]);
        assertThat((double) stats.totalEntryCnt()).isEqualTo(legacy[4]);
    }

    @Test
    @DisplayName("단건 집계: 종료 세션만 세고, 이전 루프와 같은 값을 낸다")
    void singleUserAggregateMatchesLegacyLoop() {
        long user = newUser(1);
        newSession(user, "NORMAL", 5123.25, 311, true);
        newSession(user, "ENTRY", 10250.5, 298, true);
        newSession(user, "ENTRY", 3020.125, 345, true);
        newSession(user, "NORMAL", 99999.0, 100, false); // 진행 중인 세션은 제외돼야 한다

        RunSessionStats stats = runSessionRepository.aggregateFinishedByUserId(user);

        assertThat(stats.sessionCount()).isEqualTo(3L);
        assertThat(stats.maxDist()).isEqualTo(10250.5);
        assertThat(stats.totalEntryCnt()).isEqualTo(2L);
        assertThat(stats.bestPace()).isEqualTo(298.0); // 종료 세션 311, 298, 345 중 가장 빠른 페이스. 진행 중인 100은 제외
        assertSameAsLegacy(stats, user);
    }

    @Test
    @DisplayName("단건 집계: 종료 세션이 없으면 건수 0, 응답 값은 모두 0")
    void singleUserWithoutFinishedSessions() {
        long user = newUser(1);
        newSession(user, "NORMAL", 4000.0, 300, false);

        RunSessionStats stats = runSessionRepository.aggregateFinishedByUserId(user);

        assertThat(stats.sessionCount()).isZero();
        assertThat(stats.totalDist()).isZero();
        assertThat(stats.avgPace()).isZero();
        assertThat(stats.bestPace()).isZero();
        assertSameAsLegacy(stats, user);
    }

    @Test
    @DisplayName("묶음 집계: 사용자별로 단건 집계와 같은 값을 내고, 종료 세션이 없는 사용자는 줄이 없다")
    void batchAggregateMatchesSingleAggregate() {
        long a = newUser(1);
        long b = newUser(1);
        long none = newUser(1);
        newSession(a, "NORMAL", 1000.5, 300, true);
        newSession(a, "ENTRY", 2000.25, 320, true);
        newSession(b, "NORMAL", 7777.75, 280, true);
        newSession(none, "NORMAL", 500.0, 400, false);

        Map<Long, RunSessionStats> byUser = runSessionRepository.aggregateFinishedByUserIdIn(List.of(a, b, none))
                .stream().collect(Collectors.toMap(RunSessionStatsRow::userId, RunSessionStatsRow::toStats));

        assertThat(byUser).containsOnlyKeys(a, b);
        for (long user : List.of(a, b)) {
            RunSessionStats single = runSessionRepository.aggregateFinishedByUserId(user);
            RunSessionStats batch = byUser.get(user);
            assertThat(batch.sessionCount()).isEqualTo(single.sessionCount());
            assertThat(batch.maxDist()).isEqualTo(single.maxDist());
            assertThat(batch.avgPace()).isEqualTo(single.avgPace());
            assertThat(batch.totalEntryCnt()).isEqualTo(single.totalEntryCnt());
            assertSameAsLegacy(batch, user);
        }
    }

    @Test
    @DisplayName("페이스가 없는 세션은 평균 페이스의 분모에 넣지 않는다")
    void sessionsWithoutPaceAreNotAveraged() {
        long user = newUser(1);
        newSession(user, "NORMAL", 5000.0, 300, true);
        newSession(user, "NORMAL", 3000.0, 320, true);
        newSession(user, "NORMAL", 10.0, 300, true);
        jdbc.update("UPDATE run_session SET avg_pace = NULL WHERE user_id = ? AND total_distance = 10.0", user);

        RunSessionStats stats = runSessionRepository.aggregateFinishedByUserId(user);

        assertThat(stats.sessionCount()).isEqualTo(3L);
        assertThat(stats.avgPace()).isEqualTo(310.0);
        assertThat(runSessionRepository.aggregateFinishedByUserIdIn(List.of(user)).get(0).toStats().avgPace()).isEqualTo(310.0);
    }
}
