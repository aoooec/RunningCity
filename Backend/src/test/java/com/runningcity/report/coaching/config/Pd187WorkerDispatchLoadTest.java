package com.runningcity.report.coaching.config;

import com.runningcity.report.job.service.AiJobRecoveryScheduler;
import com.runningcity.report.job.service.AiJobWorker;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class Pd187WorkerDispatchLoadTest {
    private static final int JOBS = 60;
    private static final long FAKE_PROVIDER_MILLIS = 25;

    @Test
    void syntheticBacklogDrainsImmediatelyAtDefaultAndConfiguredConcurrency()
            throws Exception {
        int defaultConcurrency = new CoachingWorkerProperties().getProviderConcurrency();
        LoadResult threeJobSentinel = runLoad(defaultConcurrency, 3);
        LoadResult productionDefault = runLoad(defaultConcurrency, JOBS);
        LoadResult configuredParallel = runLoad(4, JOBS);

        assertEquals(3, threeJobSentinel.completed());
        assertEquals(2, threeJobSentinel.maxActive());
        assertTrue(threeJobSentinel.elapsedMillis() < 1_000);
        assertEquals(JOBS, productionDefault.completed());
        assertEquals(2, productionDefault.maxActive());
        assertTrue(productionDefault.elapsedMillis() < 10_000);
        assertEquals(JOBS, configuredParallel.completed());
        assertTrue(configuredParallel.maxActive() >= 2);
        assertTrue(configuredParallel.maxActive() <= 4);
        assertTrue(configuredParallel.elapsedMillis() < productionDefault.elapsedMillis());

        System.out.printf(
                "PD187_DISPATCH_LOAD fake_provider=true external_api_calls=0 "
                        + "jobs=%d delay_ms=%d default_concurrency=2 "
                        + "default_concurrency_elapsed_ms=%d "
                        + "configured_concurrency_4_elapsed_ms=%d "
                        + "three_job_sentinel_elapsed_ms=%d%n",
                JOBS, FAKE_PROVIDER_MILLIS,
                productionDefault.elapsedMillis(), configuredParallel.elapsedMillis(),
                threeJobSentinel.elapsedMillis()
        );
    }

    private LoadResult runLoad(int concurrency, int jobs) throws Exception {
        AiJobRecoveryScheduler recovery = mock(AiJobRecoveryScheduler.class);
        AiJobWorker worker = mock(AiJobWorker.class);
        AtomicInteger remaining = new AtomicInteger(jobs);
        AtomicInteger completed = new AtomicInteger();
        AtomicInteger active = new AtomicInteger();
        AtomicInteger maxActive = new AtomicInteger();
        CountDownLatch completedAll = new CountDownLatch(jobs);
        CountDownLatch emptyObserved = new CountDownLatch(1);
        when(worker.runOne()).thenAnswer(ignored -> {
            if (remaining.getAndDecrement() <= 0) {
                emptyObserved.countDown();
                return AiJobWorker.RunOutcome.NO_JOB;
            }
            int nowActive = active.incrementAndGet();
            maxActive.accumulateAndGet(nowActive, Math::max);
            try {
                Thread.sleep(FAKE_PROVIDER_MILLIS);
            } finally {
                active.decrementAndGet();
            }
            completed.incrementAndGet();
            completedAll.countDown();
            return AiJobWorker.RunOutcome.SUCCEEDED;
        });

        CoachingWorkerProperties properties = new CoachingWorkerProperties();
        properties.setProviderConcurrency(concurrency);
        ExecutorService coordinator = Executors.newSingleThreadExecutor();
        ExecutorService workers = Executors.newFixedThreadPool(concurrency);
        try {
            CoachingJobDispatcher dispatcher = new CoachingJobDispatcher(
                    recovery, worker, properties, Clock.systemUTC(), coordinator, workers
            );
            long started = System.nanoTime();
            dispatcher.wake();
            assertTrue(completedAll.await(10, TimeUnit.SECONDS));
            assertTrue(emptyObserved.await(10, TimeUnit.SECONDS));
            long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(
                    System.nanoTime() - started
            );
            return new LoadResult(completed.get(), maxActive.get(), elapsedMillis);
        } finally {
            coordinator.shutdownNow();
            workers.shutdownNow();
        }
    }

    private record LoadResult(int completed, int maxActive, long elapsedMillis) {
    }
}
