package com.runningcity.report.job.service;

import com.runningcity.report.coaching.config.CoachingAiRuntime;
import com.runningcity.report.job.config.AiRecoveryProperties;
import com.runningcity.report.job.port.AiModelPort;
import com.runningcity.report.job.port.AiPreparedCall;
import com.runningcity.report.job.repository.AiGenerationJobClaimRepository;
import com.runningcity.report.job.repository.AiGenerationJobClaimRepository.ClaimedJob;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AiRecoveryRuntimeTest {
    private static final Instant NOW = Instant.parse("2026-09-01T00:00:00Z");

    @Test
    void pollRecoversLeasesThenRetriesBeforeClaimingOneJob() {
        AiJobRecoveryScheduler scheduler = mock(AiJobRecoveryScheduler.class);
        AiJobWorker worker = mock(AiJobWorker.class);
        AiRecoveryRuntime runtime = new AiRecoveryRuntime(
                scheduler, worker, Clock.fixed(NOW, ZoneOffset.UTC)
        );

        runtime.poll();

        var order = inOrder(scheduler, worker);
        order.verify(scheduler).recoverExpiredLegacyLeases(NOW);
        order.verify(scheduler).releaseDueLegacyRetries(NOW);
        order.verify(worker).runOne();
    }

    @Test
    void coachingPollTouchesOnlyCoachingRecoveryScope() {
        AiJobRecoveryScheduler scheduler = mock(AiJobRecoveryScheduler.class);
        AiJobWorker worker = mock(AiJobWorker.class);
        CoachingAiRuntime runtime = new CoachingAiRuntime(
                scheduler, worker, Clock.fixed(NOW, ZoneOffset.UTC)
        );

        runtime.poll();

        var order = inOrder(scheduler, worker);
        order.verify(scheduler).recoverExpiredCoachingLeases(NOW);
        order.verify(scheduler).releaseDueCoachingRetries(NOW);
        order.verify(worker).runOne();
        verify(scheduler, never()).recoverExpiredLeases(any());
        verify(scheduler, never()).releaseDueRetries(any());
    }

    @Test
    void executorRejectionBecomesTypedRetryableFailureWithoutProviderCall() {
        AiGenerationJobClaimRepository claims = mock(AiGenerationJobClaimRepository.class);
        AiJobAttemptService attempts = mock(AiJobAttemptService.class);
        AiModelPort port = mock(AiModelPort.class);
        when(port.prepare(any())).thenCallRealMethod();
        ClaimedJob claim = new ClaimedJob(
                1, 2, 3, 4, 5, "RUN_REPORT_COMPAT", 1, 3,
                "V1_REPORT_COMPAT", 1, "a".repeat(64), "{}"
        );
        when(claims.claimNext(eq("worker"), eq(NOW), any()))
                .thenReturn(Optional.of(claim));
        AiRecoveryProperties properties = properties();
        AiJobWorker worker = new AiJobWorker(
                "worker", claims, attempts, new AiJobRetryPolicy(properties),
                port, properties, Clock.fixed(NOW, ZoneOffset.UTC),
                new RejectingExecutor()
        );

        assertEquals(AiJobWorker.RunOutcome.FAILED_RETRYABLE, worker.runOne());

        verify(port, never()).generate(any(), any());
        verify(attempts).completeFailure(
                eq(claim), eq("worker"), any(AiJobRetryPolicy.Decision.class), eq(NOW)
        );
    }

    @Test
    void jobAndInputTypeMismatchFailsBeforeAnyProviderCall() {
        AiGenerationJobClaimRepository claims = mock(AiGenerationJobClaimRepository.class);
        AiJobAttemptService attempts = mock(AiJobAttemptService.class);
        AiModelPort port = mock(AiModelPort.class);
        ClaimedJob claim = new ClaimedJob(1, 2, 3, 4, 5, "RUN_REPORT_COMPAT", 1, 1,
                "RUN_COACHING_V1", 1, "a".repeat(64), "{}");
        when(claims.claimNext(eq("worker"), eq(NOW), any())).thenReturn(Optional.of(claim));
        AiRecoveryProperties properties = properties();
        AiJobWorker worker = new AiJobWorker("worker", claims, attempts,
                new AiJobRetryPolicy(properties), port, properties,
                Clock.fixed(NOW, ZoneOffset.UTC), new RejectingExecutor());

        assertEquals(AiJobWorker.RunOutcome.FAILED_FINAL, worker.runOne());
        verify(port, never()).prepare(any());
        verify(attempts).completeBeforeProviderCallFailure(
                eq(claim), eq("worker"), any(AiJobRetryPolicy.Decision.class), eq(NOW));
    }

    @Test
    void coachingWithoutAuditFailsBeforeTransport() {
        AiGenerationJobClaimRepository claims = mock(AiGenerationJobClaimRepository.class);
        AiJobAttemptService attempts = mock(AiJobAttemptService.class);
        AiModelPort port = mock(AiModelPort.class);
        ClaimedJob claim = new ClaimedJob(1, 2, 3, 4, 5, "RUN_COACHING_V1", 1, 1,
                "RUN_COACHING_V1", 1, "a".repeat(64), "{}");
        AiPreparedCall prepared = mock(AiPreparedCall.class);
        when(prepared.audit()).thenReturn(Optional.empty());
        when(port.prepare(any())).thenReturn(prepared);
        when(claims.claimNext(eq("worker"), eq(NOW), any())).thenReturn(Optional.of(claim));
        AiRecoveryProperties properties = properties();
        AiJobWorker worker = new AiJobWorker("worker", claims, attempts,
                new AiJobRetryPolicy(properties), port, properties,
                Clock.fixed(NOW, ZoneOffset.UTC), new RejectingExecutor());

        assertEquals(AiJobWorker.RunOutcome.FAILED_FINAL, worker.runOne());
        verify(prepared, never()).execute(any());
        verify(attempts).completeBeforeProviderCallFailure(
                eq(claim), eq("worker"), any(AiJobRetryPolicy.Decision.class), eq(NOW));
    }

    @Test
    void coachingScopeNeverClaimsLegacyJobs() {
        AiGenerationJobClaimRepository claims = mock(AiGenerationJobClaimRepository.class);
        AiJobAttemptService attempts = mock(AiJobAttemptService.class);
        AiModelPort port = mock(AiModelPort.class);
        AiRecoveryProperties properties = properties();
        when(claims.claimNextCoaching(eq("coaching-worker"), eq(NOW), any()))
                .thenReturn(Optional.empty());
        AiJobWorker worker = new AiJobWorker(
                "coaching-worker", claims, attempts,
                new AiJobRetryPolicy(properties), port,
                properties.getProviderTimeout(), properties.getLeaseDuration(),
                AiJobWorker.ClaimScope.COACHING,
                Clock.fixed(NOW, ZoneOffset.UTC), new RejectingExecutor()
        );

        assertEquals(AiJobWorker.RunOutcome.NO_JOB, worker.runOne());

        verify(claims).claimNextCoaching(eq("coaching-worker"), eq(NOW), any());
        verify(claims, never()).claimNext(any(), any(), any());
        verify(claims, never()).claimNextLegacy(any(), any(), any());
    }

    private AiRecoveryProperties properties() {
        AiRecoveryProperties properties = new AiRecoveryProperties();
        properties.setProviderTimeout(Duration.ofSeconds(1));
        properties.setLeaseDuration(Duration.ofSeconds(5));
        properties.setMaxAttempts(3);
        properties.setBackoff(List.of(Duration.ofMillis(200), Duration.ofMillis(400)));
        return properties;
    }

    private static final class RejectingExecutor extends AbstractExecutorService {
        @Override public void shutdown() { }
        @Override public List<Runnable> shutdownNow() { return List.of(); }
        @Override public boolean isShutdown() { return false; }
        @Override public boolean isTerminated() { return false; }
        @Override public boolean awaitTermination(long timeout, TimeUnit unit) {
            return false;
        }
        @Override public void execute(Runnable command) {
            throw new RejectedExecutionException("saturated");
        }
    }
}
