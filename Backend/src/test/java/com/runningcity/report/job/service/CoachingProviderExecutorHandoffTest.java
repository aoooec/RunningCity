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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CoachingProviderExecutorHandoffTest {
    private static final Instant NOW = Instant.parse("2026-09-06T00:00:00Z");

    @Test
    void zeroQueueRejectsDeterministicallyBetweenCompletedCallAndNextTake()
            throws Exception {
        ObservedSynchronousQueue queue = new ObservedSynchronousQueue();
        BlockingAfterFirstCallExecutor executor =
                new BlockingAfterFirstCallExecutor(queue);
        executor.prestartAllCoreThreads();
        assertTrue(queue.awaitTakeCount(1));

        AiGenerationJobClaimRepository claims = mock(AiGenerationJobClaimRepository.class);
        AiJobAttemptService attempts = mock(AiJobAttemptService.class);
        ClaimedJob first = claim(1L);
        ClaimedJob rejected = claim(2L);
        ClaimedJob afterConsumerReady = claim(3L);
        when(claims.claimNextCoaching(eq("handoff-worker"), eq(NOW), any()))
                .thenReturn(
                        Optional.of(first), Optional.of(rejected),
                        Optional.of(afterConsumerReady), Optional.empty()
                );
        when(attempts.completeCoachingSuccess(any(), eq("handoff-worker"), any(), eq(NOW)))
                .thenReturn(AiJobState.SUCCEEDED);
        CountingCoachingPort provider = new CountingCoachingPort();
        AiJobWorker worker = new AiJobWorker(
                "handoff-worker", claims, attempts,
                new AiJobRetryPolicy(List.of(Duration.ofSeconds(30))),
                provider, Duration.ofSeconds(1), Duration.ofSeconds(2),
                AiJobWorker.ClaimScope.COACHING,
                Clock.fixed(NOW, ZoneOffset.UTC), executor
        );

        try {
            assertEquals(AiJobWorker.RunOutcome.SUCCEEDED, worker.runOne());
            assertTrue(executor.afterFirstCall.await(1, TimeUnit.SECONDS));

            assertEquals(AiJobWorker.RunOutcome.FAILED_RETRYABLE, worker.runOne());
            assertEquals(1, provider.calls.get());

            executor.allowNextTake.countDown();
            assertTrue(queue.awaitTakeCount(2));
            assertEquals(AiJobWorker.RunOutcome.SUCCEEDED, worker.runOne());
            assertEquals(2, provider.calls.get());
        } finally {
            executor.allowNextTake.countDown();
            executor.shutdownNow();
        }

        ArgumentCaptor<AiJobRetryPolicy.Decision> decision =
                ArgumentCaptor.forClass(AiJobRetryPolicy.Decision.class);
        verify(attempts).completeFailure(
                eq(rejected), eq("handoff-worker"), decision.capture(), eq(NOW)
        );
        assertEquals(AiJobState.FAILED_RETRYABLE, decision.getValue().state());
        assertEquals(AiJobErrorCode.INFRASTRUCTURE_TEMPORARY,
                decision.getValue().errorCode());
        assertEquals(NOW.plusSeconds(30), decision.getValue().nextAttemptAt());
        verify(attempts, times(3)).markProviderCallStarted(any(), eq("handoff-worker"), eq(NOW), any());
    }

    private static ClaimedJob claim(long id) {
        return new ClaimedJob(
                id, id, id, id, id, "RUN_COACHING_V1", 1, 3,
                "RUN_COACHING_V1", 2, "%064d".formatted(id), "{}"
        );
    }

    private static final class ObservedSynchronousQueue
            extends SynchronousQueue<Runnable> {
        private final AtomicInteger takes = new AtomicInteger();

        @Override
        public Runnable take() throws InterruptedException {
            takes.incrementAndGet();
            return super.take();
        }

        boolean awaitTakeCount(int expected) throws InterruptedException {
            long deadline = System.nanoTime() + Duration.ofSeconds(1).toNanos();
            while (System.nanoTime() < deadline && takes.get() < expected) {
                Thread.sleep(1L);
            }
            return takes.get() >= expected;
        }
    }

    private static final class BlockingAfterFirstCallExecutor extends ThreadPoolExecutor {
        private final AtomicBoolean first = new AtomicBoolean(true);
        private final CountDownLatch afterFirstCall = new CountDownLatch(1);
        private final CountDownLatch allowNextTake = new CountDownLatch(1);

        private BlockingAfterFirstCallExecutor(SynchronousQueue<Runnable> queue) {
            super(1, 1, 0L, TimeUnit.MILLISECONDS, queue, new AbortPolicy());
        }

        @Override
        protected void afterExecute(Runnable runnable, Throwable failure) {
            if (!first.compareAndSet(true, false)) return;
            afterFirstCall.countDown();
            try {
                allowNextTake.await();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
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
