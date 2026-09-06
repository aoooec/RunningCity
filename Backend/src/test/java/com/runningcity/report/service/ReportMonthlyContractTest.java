package com.runningcity.report.service;

import com.runningcity.report.repository.ReportCoachingProjectionRepository;
import com.runningcity.report.repository.ReportNativeRepository;
import com.runningcity.report.repository.ReportRepository;
import com.runningcity.report.repository.RunAiReportRepository;
import com.runningcity.run.entity.RunSession;
import org.junit.jupiter.api.Test;
import org.springframework.data.jpa.repository.Query;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ReportMonthlyContractTest {
    @Test
    void monthlyRepositoryContractExcludesUnfinalizedSessions() throws Exception {
        Method method = ReportRepository.class.getMethod(
                "findMonthlySessions", Long.class, Instant.class, Instant.class
        );

        assertTrue(method.getAnnotation(Query.class).value().contains("rs.endTime is not null"));
    }

    @Test
    void onlyCompletionAppliedSessionsReceiveCoachingCompletedClassification() {
        ReportRepository reports = mock(ReportRepository.class);
        ReportCoachingProjectionRepository coaching =
                mock(ReportCoachingProjectionRepository.class);
        RunSession completed = run(11L);
        RunSession normal = run(12L);
        when(reports.findMonthlySessions(eq(7L), any(), any()))
                .thenReturn(List.of(completed, normal));
        when(coaching.findCoachingCompletedSessionIds(7L, List.of(11L, 12L)))
                .thenReturn(Set.of(11L));
        ReportService service = new ReportService(
                reports,
                mock(ReportNativeRepository.class),
                mock(RunAiReportRepository.class),
                coaching
        );

        var response = service.getMonthly(7L, 2026, 9);

        assertEquals("COACHING_MISSION_COMPLETED",
                response.records().get(0).completionClassification());
        assertEquals("RUN_COMPLETED",
                response.records().get(1).completionClassification());
    }

    @Test
    void missingMeasurementsRemainNullInsteadOfBecomingSyntheticZeroes() {
        ReportRepository reports = mock(ReportRepository.class);
        ReportCoachingProjectionRepository coaching =
                mock(ReportCoachingProjectionRepository.class);
        RunSession missing = run(21L, null, null, null);
        when(reports.findMonthlySessions(eq(7L), any(), any()))
                .thenReturn(List.of(missing));
        when(coaching.findCoachingCompletedSessionIds(7L, List.of(21L)))
                .thenReturn(Set.of());
        ReportService service = service(reports, coaching);

        var response = service.getMonthly(7L, 2026, 9);

        assertEquals(null, response.monthSummary().totalDistanceKm());
        assertEquals(null, response.monthSummary().avgPace());
        assertEquals(null, response.records().getFirst().distanceKm());
        assertEquals(null, response.records().getFirst().avgPace());
        assertEquals(null, response.records().getFirst().runningTime());
    }

    @Test
    void monthlySummaryAveragesOnlyMeasuredValuesAndPreservesMeasuredZero() {
        ReportRepository reports = mock(ReportRepository.class);
        ReportCoachingProjectionRepository coaching =
                mock(ReportCoachingProjectionRepository.class);
        RunSession missing = run(31L, null, null, null);
        RunSession measured = run(32L, 1_250.0, 300, 0);
        when(reports.findMonthlySessions(eq(7L), any(), any()))
                .thenReturn(List.of(missing, measured));
        when(coaching.findCoachingCompletedSessionIds(7L, List.of(31L, 32L)))
                .thenReturn(Set.of());
        ReportService service = service(reports, coaching);

        var response = service.getMonthly(7L, 2026, 9);

        assertEquals(1.3, response.monthSummary().totalDistanceKm());
        assertEquals("5'00", response.monthSummary().avgPace());
        assertEquals("0:00:00", response.records().get(1).runningTime());
    }

    private ReportService service(
            ReportRepository reports,
            ReportCoachingProjectionRepository coaching
    ) {
        return new ReportService(
                reports,
                mock(ReportNativeRepository.class),
                mock(RunAiReportRepository.class),
                coaching
        );
    }

    private RunSession run(long sessionId) {
        return run(sessionId, 1_000.0, 300, 60);
    }

    private RunSession run(
            long sessionId,
            Double totalDistance,
            Integer avgPace,
            Integer duration
    ) {
        RunSession run = mock(RunSession.class);
        when(run.getSessionId()).thenReturn(sessionId);
        when(run.getStartTime()).thenReturn(Instant.parse("2026-09-05T00:00:00Z"));
        when(run.getTotalDistance()).thenReturn(totalDistance);
        when(run.getAvgPace()).thenReturn(avgPace);
        when(run.getDuration()).thenReturn(duration);
        when(run.getType()).thenReturn("NORMAL");
        return run;
    }
}
