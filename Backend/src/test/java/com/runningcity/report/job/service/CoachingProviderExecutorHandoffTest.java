package com.runningcity.report.job.service;

import com.runningcity.report.coaching.envelope.DistanceEnvelopeResult;
import com.runningcity.report.coaching.output.RunCoachingOutputV1;
import com.runningcity.report.coaching.output.ValidatedCoachingOutputV1;
import com.runningcity.report.job.domain.AiJobErrorCode;
import com.runningcity.report.job.domain.AiJobState;
import com.runningcity.report.job.port.AiModelPort;
import com.runningcity.report.job.port.AiModelRequest;
import com.runningcity.report.job.port.AiModelResult;
import com.runningcity.report.job.port.AiProviderRequestAudit;
import com.runningcity.report.job.repository.AiGenerationJobClaimRepository;
import com.runningcity.report.job.repository.AiGenerationJobClaimRepository.ClaimedJob;
import com.runningcity.report.provider.gateway.ProviderCoachingResult;
import com.runningcity.report.provider.gateway.ProviderResponseMetadata;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CoachingProviderExecutorHandoffTest {
    private static final Instant NOW = Instant.parse("2026-09-06T00:00:00Z");

    @Test
    void boundedQueueAcceptsContinuousSubmitAcrossCompletedCallHandoff()
            throws Exception {
        BlockingAfterFirstCallExecutor executor =
                new BlockingAfterFirstCallExecutor();
        executor.prestartAllCoreThreads();
        AiGenerationJobClaimRepository claims = mock(AiGenerationJobClaimRepository.class);
        AiJobAttemptService attempts = successfulAttempts();
        when(claims.claimNextCoaching(eq("handoff-worker"), eq(NOW), any()))
                .thenReturn(Optional.of(claim(1L)), Optional.of(claim(2L)));
        CountingCoachingPort provider = new CountingCoachingPort();
        AiJobWorker worker = worker(
                claims, attempts, provider, executor, Duration.ofSeconds(1)
        );

        try (ExecutorService caller = Executors.newSingleThreadExecutor()) {
            assertEquals(AiJobWorker.RunOutcome.SUCCEEDED, worker.runOne());
            assertTrue(executor.afterFirstCall.await(1, TimeUnit.SECONDS));

            Future<AiJobWorker.RunOutcome> second = caller.submit(worker::runOne);
            assertTrue(awaitQueueSize(executor, 1));
            executor.allowNextTask.countDown();

            assertEquals(AiJobWorker.RunOutcome.SUCCEEDED,
                    second.get(1, TimeUnit.SECONDS));
            assertEquals(2, provider.calls.get());
            verify(attempts, times(2)).markProviderCallStarted(
                    any(), eq("handoff-worker"), eq(NOW), any()
            );
        } finally {
            executor.allowNextTask.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void queueStartTimeoutCancelsBeforeTaskRunAndNeverMarksOrCallsProvider()
            throws Exception {
        BlockingBeforeExecuteExecutor executor = new BlockingBeforeExecuteExecutor();
        executor.prestartAllCoreThreads();
        AiGenerationJobClaimRepository claims = oneClaim();
        AiJobAttemptService attempts = mock(AiJobAttemptService.class);
        CountingCoachingPort provider = new CountingCoachingPort();
        AiJobWorker worker = worker(
                claims, attempts, provider, executor, Duration.ofMillis(20)
        );

        try {
            assertEquals(AiJobWorker.RunOutcome.FAILED_RETRYABLE, worker.runOne());
            assertTrue(executor.beforeRun.await(1, TimeUnit.SECONDS));
            executor.allowRun.countDown();
            assertTrue(executor.afterRun.await(1, TimeUnit.SECONDS));
        } finally {
            executor.allowRun.countDown();
            executor.shutdownNow();
        }

        assertEquals(0, provider.calls.get());
        verify(attempts, never()).markProviderCallStarted(any(), any(), any(), any());
        verifyRetryableBeforeProvider(attempts, claim(1L));
    }

    @Test
    void saturatedQueueFailsAdmissionWithoutAuditOrProviderCall() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch running = new CountDownLatch(1);
        ThreadPoolExecutor executor = boundedExecutor();
        executor.execute(() -> {
            running.countDown();
            await(release);
        });
        assertTrue(running.await(1, TimeUnit.SECONDS));
        executor.execute(() -> await(release));
        assertTrue(awaitQueueSize(executor, 1));
        AiGenerationJobClaimRepository claims = oneClaim();
        AiJobAttemptService attempts = mock(AiJobAttemptService.class);
        CountingCoachingPort provider = new CountingCoachingPort();

        try {
            assertEquals(AiJobWorker.RunOutcome.FAILED_RETRYABLE,
                    worker(claims, attempts, provider, executor, Duration.ofMillis(20))
                            .runOne());
        } finally {
            release.countDown();
            executor.shutdownNow();
        }

        assertEquals(0, provider.calls.get());
        verify(attempts, never()).markProviderCallStarted(any(), any(), any(), any());
        verifyRetryableBeforeProvider(attempts, claim(1L));
    }

    @Test
    void shutdownExecutorFailsAdmissionWithoutAuditOrProviderCall() {
        ThreadPoolExecutor executor = boundedExecutor();
        executor.shutdownNow();
        AiGenerationJobClaimRepository claims = oneClaim();
        AiJobAttemptService attempts = mock(AiJobAttemptService.class);
        CountingCoachingPort provider = new CountingCoachingPort();

        assertEquals(AiJobWorker.RunOutcome.FAILED_RETRYABLE,
                worker(claims, attempts, provider, executor, Duration.ofMillis(20))
                        .runOne());

        assertEquals(0, provider.calls.get());
        verify(attempts, never()).markProviderCallStarted(any(), any(), any(), any());
        verifyRetryableBeforeProvider(attempts, claim(1L));
    }

    @Test
    void auditFailureInsideStartedTaskPreventsProviderCall() {
        ThreadPoolExecutor executor = boundedExecutor();
        AiGenerationJobClaimRepository claims = oneClaim();
        AiJobAttemptService attempts = mock(AiJobAttemptService.class);
        doThrow(new IllegalStateException("audit unavailable"))
                .when(attempts).markProviderCallStarted(any(), any(), any(), any());
        CountingCoachingPort provider = new CountingCoachingPort();

        try {
            assertEquals(AiJobWorker.RunOutcome.FAILED_RETRYABLE,
                    worker(claims, attempts, provider, executor, Duration.ofSeconds(1))
                            .runOne());
        } finally {
            executor.shutdownNow();
        }

        assertEquals(0, provider.calls.get());
        verifyRetryableBeforeProvider(attempts, claim(1L));
        verify(attempts, never()).completeFailure(any(), any(), any(), any());
    }

    private static AiGenerationJobClaimRepository oneClaim() {
        AiGenerationJobClaimRepository claims = mock(AiGenerationJobClaimRepository.class);
        when(claims.claimNextCoaching(eq("handoff-worker"), eq(NOW), any()))
                .thenReturn(Optional.of(claim(1L)));
        return claims;
    }

    private static AiJobAttemptService successfulAttempts() {
        AiJobAttemptService attempts = mock(AiJobAttemptService.class);
        when(attempts.completeCoachingSuccess(any(), eq("handoff-worker"), any(), eq(NOW)))
                .thenReturn(AiJobState.SUCCEEDED);
        return attempts;
    }

    private static AiJobWorker worker(
            AiGenerationJobClaimRepository claims,
            AiJobAttemptService attempts,
            CountingCoachingPort provider,
            ExecutorService executor,
            Duration queueStartWait
    ) {
        return new AiJobWorker(
                "handoff-worker", claims, attempts,
                new AiJobRetryPolicy(List.of(Duration.ofSeconds(30))),
                provider, Duration.ofSeconds(1), queueStartWait,
                Duration.ofSeconds(10), AiJobWorker.ClaimScope.COACHING,
                Clock.fixed(NOW, ZoneOffset.UTC), executor
        );
    }

    private static void verifyRetryableBeforeProvider(
            AiJobAttemptService attempts,
            ClaimedJob claim
    ) {
        ArgumentCaptor<AiJobRetryPolicy.Decision> decision =
                ArgumentCaptor.forClass(AiJobRetryPolicy.Decision.class);
        verify(attempts).completeBeforeProviderCallFailure(
                eq(claim), eq("handoff-worker"), decision.capture(), eq(NOW)
        );
        assertEquals(AiJobErrorCode.INFRASTRUCTURE_TEMPORARY,
                decision.getValue().errorCode());
        assertEquals(AiJobState.FAILED_RETRYABLE, decision.getValue().state());
        assertEquals(NOW.plusSeconds(30), decision.getValue().nextAttemptAt());
    }

    private static ThreadPoolExecutor boundedExecutor() {
        ThreadPoolExecutor executor = new ThreadPoolExecutor(
                1, 1, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(1), new ThreadPoolExecutor.AbortPolicy()
        );
        executor.prestartAllCoreThreads();
        return executor;
    }

    private static boolean awaitQueueSize(ThreadPoolExecutor executor, int expected)
            throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(1).toNanos();
        while (System.nanoTime() < deadline && executor.getQueue().size() < expected) {
            Thread.sleep(1L);
        }
        return executor.getQueue().size() >= expected;
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private static ClaimedJob claim(long id) {
        return new ClaimedJob(
                id, id, id, id, id, "RUN_COACHING_V1", 1, 3,
                "RUN_COACHING_V1", 2, "%064d".formatted(id), "{}"
        );
    }

    private static final class BlockingAfterFirstCallExecutor extends ThreadPoolExecutor {
        private final AtomicBoolean first = new AtomicBoolean(true);
        private final CountDownLatch afterFirstCall = new CountDownLatch(1);
        private final CountDownLatch allowNextTask = new CountDownLatch(1);

        private BlockingAfterFirstCallExecutor() {
            super(1, 1, 0L, TimeUnit.MILLISECONDS,
                    new ArrayBlockingQueue<>(1), new AbortPolicy());
        }

        @Override
        protected void afterExecute(Runnable runnable, Throwable failure) {
            if (!first.compareAndSet(true, false)) return;
            afterFirstCall.countDown();
            await(allowNextTask);
        }
    }

    private static final class BlockingBeforeExecuteExecutor extends ThreadPoolExecutor {
        private final CountDownLatch beforeRun = new CountDownLatch(1);
        private final CountDownLatch allowRun = new CountDownLatch(1);
        private final CountDownLatch afterRun = new CountDownLatch(1);

        private BlockingBeforeExecuteExecutor() {
            super(1, 1, 0L, TimeUnit.MILLISECONDS,
                    new ArrayBlockingQueue<>(1), new AbortPolicy());
        }

        @Override
        protected void beforeExecute(Thread thread, Runnable runnable) {
            beforeRun.countDown();
            await(allowRun);
        }

        @Override
        protected void afterExecute(Runnable runnable, Throwable failure) {
            afterRun.countDown();
        }
    }

    private static final class CountingCoachingPort implements AiModelPort {
        private final AtomicInteger calls = new AtomicInteger();

        @Override
        public AiModelResult generate(AiModelRequest request, Duration timeout) {
            calls.incrementAndGet();
            RunCoachingOutputV1 output = new RunCoachingOutputV1(
                    RunCoachingOutputV1.OUTPUT_KIND,
                    RunCoachingOutputV1.SCHEMA_VERSION,
                    RunCoachingOutputV1.ResultKind.REPORT_ONLY,
                    new RunCoachingOutputV1.Report(
                            "deterministic handoff result",
                            List.of(RunCoachingOutputV1.EvidenceRef.CURRENT_DISTANCE_OUTCOME)
                    ),
                    null
            );
            return AiModelResult.coaching(
                    "local-fake",
                    new ProviderCoachingResult(
                            new ValidatedCoachingOutputV1(
                                    output,
                                    DistanceEnvelopeResult.NoProposalReason.DISTANCE_MISSING
                            ),
                            new ProviderResponseMetadata(
                                    "local-fake", null, null, null, null, 1L
                            )
                    )
            );
        }

        @Override
        public Optional<AiProviderRequestAudit> requestAudit(AiModelRequest request) {
            return Optional.of(new AiProviderRequestAudit(
                    "2", "RUN_COACHING_PROMPT_V2", request.canonicalSha256()
            ));
        }
    }
}
