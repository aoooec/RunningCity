package com.runningcity.report.job.service;

import com.runningcity.report.job.domain.AiJobErrorCode;
import com.runningcity.report.job.port.AiModelFailure;
import com.runningcity.report.job.port.AiModelPort;
import com.runningcity.report.job.port.AiModelRequest;
import com.runningcity.report.job.port.AiModelResult;
import com.runningcity.report.job.port.AiProviderRequestAudit;
import com.runningcity.report.job.repository.AiGenerationJobClaimRepository;
import com.runningcity.report.job.repository.AiGenerationJobClaimRepository.ClaimedJob;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AiJobWorkerDeadlineTest {
    @Test
    void outerDeadlineCancelsOneCallBeforeItsLeaseCanExpire() throws Exception {
        Instant now = Instant.parse("2026-09-06T00:00:00Z");
        Duration attemptDeadline = Duration.ofMillis(50);
        Duration leaseDuration = Duration.ofMillis(120);
        ClaimedJob claim = new ClaimedJob(
                1L, 2L, 3L, 4L, 5L, "RUN_COACHING_V1", 1, 1,
                "RUN_COACHING_V1", 2, "a".repeat(64), "{}"
        );
        AiGenerationJobClaimRepository claims = mock(AiGenerationJobClaimRepository.class);
        when(claims.claimNextCoaching("worker", now, now.plus(leaseDuration)))
                .thenReturn(Optional.of(claim));
        AiJobAttemptService attempts = mock(AiJobAttemptService.class);
        BlockingPort port = new BlockingPort();

        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            AiJobWorker worker = new AiJobWorker(
                    "worker", claims, attempts, new AiJobRetryPolicy(List.of()),
                    port, attemptDeadline, leaseDuration,
                    AiJobWorker.ClaimScope.COACHING,
                    Clock.fixed(now, ZoneOffset.UTC), executor
            );

            assertEquals(AiJobWorker.RunOutcome.FAILED_FINAL, worker.runOne());
        }

        assertTrue(port.started.await(1, TimeUnit.SECONDS));
        assertTrue(port.interrupted.await(1, TimeUnit.SECONDS));
        assertEquals(1, port.calls.get());
        assertEquals(attemptDeadline, port.observedDeadline.get());
        verify(attempts).markProviderCallStarted(eq(claim), eq("worker"), eq(now), any());
        ArgumentCaptor<AiJobRetryPolicy.Decision> decision =
                ArgumentCaptor.forClass(AiJobRetryPolicy.Decision.class);
        verify(attempts).completeFailure(eq(claim), eq("worker"), decision.capture(), eq(now));
        assertEquals(AiJobErrorCode.RETRY_EXHAUSTED_TIMEOUT,
                decision.getValue().errorCode());
    }

    private static final class BlockingPort implements AiModelPort {
        private final AtomicInteger calls = new AtomicInteger();
        private final AtomicReference<Duration> observedDeadline = new AtomicReference<>();
        private final CountDownLatch started = new CountDownLatch(1);
        private final CountDownLatch interrupted = new CountDownLatch(1);

        @Override
        public AiModelResult generate(AiModelRequest request, Duration timeout) {
            calls.incrementAndGet();
            observedDeadline.set(timeout);
            started.countDown();
            try {
                new CountDownLatch(1).await();
                throw new AssertionError("blocking provider unexpectedly released");
            } catch (InterruptedException expected) {
                interrupted.countDown();
                Thread.currentThread().interrupt();
                throw new AiModelFailure(AiModelFailure.Kind.TEMPORARY_INFRASTRUCTURE);
            }
        }

        @Override
        public Optional<AiProviderRequestAudit> requestAudit(AiModelRequest request) {
            return Optional.of(new AiProviderRequestAudit(
                    "2", "RUN_COACHING_PROMPT_V2", "b".repeat(64)
            ));
        }
    }
}
