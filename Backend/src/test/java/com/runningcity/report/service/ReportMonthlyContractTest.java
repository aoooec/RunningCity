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

    private RunSession run(long sessionId) {
        RunSession run = mock(RunSession.class);
        when(run.getSessionId()).thenReturn(sessionId);
        when(run.getStartTime()).thenReturn(Instant.parse("2026-09-05T00:00:00Z"));
        when(run.getTotalDistance()).thenReturn(1_000.0);
        when(run.getAvgPace()).thenReturn(300);
        when(run.getDuration()).thenReturn(60);
        when(run.getType()).thenReturn("NORMAL");
        return run;
    }
}
