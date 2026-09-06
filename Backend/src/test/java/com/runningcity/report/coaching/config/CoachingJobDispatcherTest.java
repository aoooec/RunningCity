package com.runningcity.report.coaching.config;

import com.runningcity.report.job.service.AiJobRecoveryScheduler;
import com.runningcity.report.job.service.AiJobWorker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CoachingJobDispatcherTest {
    private final ExecutorService coordinator = Executors.newSingleThreadExecutor();
    private final ExecutorService workers = Executors.newFixedThreadPool(1);

    @AfterEach
    void shutDownExecutors() {
        coordinator.shutdownNow();
        workers.shutdownNow();
    }

    @Test
    void oneWakeDrainsBacklogWithoutWaitingForAnotherPoll() throws Exception {
        AiJobRecoveryScheduler recovery = mock(AiJobRecoveryScheduler.class);
        AiJobWorker worker = mock(AiJobWorker.class);
        CountDownLatch drained = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        when(worker.runOne()).thenAnswer(ignored -> {
            if (calls.incrementAndGet() <= 3) return AiJobWorker.RunOutcome.SUCCEEDED;
            drained.countDown();
            return AiJobWorker.RunOutcome.NO_JOB;
        });
        CoachingJobDispatcher dispatcher = dispatcher(recovery, worker, 8);

        dispatcher.wake();

        assertTrue(drained.await(2, TimeUnit.SECONDS));
        verify(worker, times(4)).runOne();
        verify(recovery).recoverExpiredCoachingLeases(any());
        verify(recovery).releaseDueCoachingRetries(any());
    }

    @Test
    void exhaustedBatchImmediatelySchedulesAnotherBoundedCycle() throws Exception {
        AiJobRecoveryScheduler recovery = mock(AiJobRecoveryScheduler.class);
        AiJobWorker worker = mock(AiJobWorker.class);
        CountDownLatch drained = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        when(worker.runOne()).thenAnswer(ignored -> {
            if (calls.incrementAndGet() <= 4) return AiJobWorker.RunOutcome.SUCCEEDED;
            drained.countDown();
            return AiJobWorker.RunOutcome.NO_JOB;
        });
        CoachingJobDispatcher dispatcher = dispatcher(recovery, worker, 2);

        dispatcher.wake();

        assertTrue(drained.await(2, TimeUnit.SECONDS));
        verify(worker, times(5)).runOne();
        verify(recovery, atLeast(3)).recoverExpiredCoachingLeases(any());
        verify(recovery, atLeast(3)).releaseDueCoachingRetries(any());
    }

    @Test
    void retryableBacklogReschedulesOnlyAtDrainBoundThenWaitsForRecoveryWake()
            throws Exception {
        AiJobRecoveryScheduler recovery = mock(AiJobRecoveryScheduler.class);
        AiJobWorker worker = mock(AiJobWorker.class);
        CountDownLatch emptyObserved = new CountDownLatch(1);
        AtomicInteger calls = new AtomicInteger();
        when(worker.runOne()).thenAnswer(ignored -> {
            if (calls.incrementAndGet() <= 60) {
                return AiJobWorker.RunOutcome.FAILED_RETRYABLE;
            }
            emptyObserved.countDown();
            return AiJobWorker.RunOutcome.NO_JOB;
        });
        CoachingJobDispatcher dispatcher = dispatcher(recovery, worker, 32);

        dispatcher.wake();

        assertTrue(emptyObserved.await(2, TimeUnit.SECONDS));
        verify(worker, times(61)).runOne();
        verify(recovery, times(2)).recoverExpiredCoachingLeases(any());
        verify(recovery, times(2)).releaseDueCoachingRetries(any());
    }

    private CoachingJobDispatcher dispatcher(
            AiJobRecoveryScheduler recovery,
            AiJobWorker worker,
            int maxJobsPerDrain
    ) {
        CoachingWorkerProperties properties = new CoachingWorkerProperties();
        // These drain-cycle tests intentionally exercise one worker. Default
        // concurrency is covered independently by the wiring/configuration tests.
        properties.setProviderConcurrency(1);
        properties.setMaxJobsPerDrain(maxJobsPerDrain);
        properties.setMaxDrainDuration(Duration.ofSeconds(1));
        return new CoachingJobDispatcher(
                recovery, worker, properties,
                Clock.fixed(Instant.parse("2026-09-06T00:00:00Z"), ZoneOffset.UTC),
                coordinator, workers
        );
    }
}
