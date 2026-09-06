package com.runningcity.report.coaching.config;

import com.runningcity.report.job.service.AiJobRecoveryScheduler;
import com.runningcity.report.job.service.AiJobWorker;
import lombok.extern.slf4j.Slf4j;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Coalesces advisory local wake signals and drains the durable database queue
 * in bounded cycles. The database remains the source of truth.
 */
@Slf4j
public final class CoachingJobDispatcher {
    private final AiJobRecoveryScheduler recovery;
    private final AiJobWorker worker;
    private final Clock clock;
    private final ExecutorService coordinatorExecutor;
    private final ExecutorService workerExecutor;
    private final int concurrency;
    private final int maxJobsPerDrain;
    private final long maxDrainNanos;
    private final AtomicBoolean running = new AtomicBoolean();
    private final AtomicBoolean wakeRequested = new AtomicBoolean();

    public CoachingJobDispatcher(
            AiJobRecoveryScheduler recovery,
            AiJobWorker worker,
            CoachingWorkerProperties properties,
            Clock clock,
            ExecutorService coordinatorExecutor,
            ExecutorService workerExecutor
    ) {
        properties.validateWorker();
        this.recovery = recovery;
        this.worker = worker;
        this.clock = clock;
        this.coordinatorExecutor = coordinatorExecutor;
        this.workerExecutor = workerExecutor;
        this.concurrency = properties.getProviderConcurrency();
        this.maxJobsPerDrain = properties.getMaxJobsPerDrain();
        this.maxDrainNanos = properties.getMaxDrainDuration().toNanos();
    }

    public void wake() {
        wakeRequested.set(true);
        startIfIdle();
    }

    private void startIfIdle() {
        if (!running.compareAndSet(false, true)) return;
        try {
            coordinatorExecutor.execute(this::drainCycle);
        } catch (RejectedExecutionException shutdown) {
            running.set(false);
            log.debug("event=coaching_dispatch_skipped errorCode=EXECUTOR_UNAVAILABLE");
        }
    }

    private void drainCycle() {
        boolean reschedule = false;
        try {
            wakeRequested.set(false);
            Instant now = clock.instant();
            recovery.recoverExpiredCoachingLeases(now);
            recovery.releaseDueCoachingRetries(now);

            long deadline = System.nanoTime() + maxDrainNanos;
            AtomicInteger tickets = new AtomicInteger(maxJobsPerDrain);
            AtomicInteger processed = new AtomicInteger();
            List<Future<?>> drains = new ArrayList<>(concurrency);
            for (int index = 0; index < concurrency; index++) {
                drains.add(workerExecutor.submit(
                        () -> drainWorker(tickets, processed, deadline)
                ));
            }
            for (Future<?> drain : drains) {
                drain.get();
            }
            reschedule = processed.get() >= maxJobsPerDrain
                    || (processed.get() > 0 && System.nanoTime() >= deadline);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            log.debug("event=coaching_dispatch_interrupted errorCode=DISPATCH_INTERRUPTED");
        } catch (Exception failure) {
            log.error("event=coaching_dispatch_failed errorCode=DISPATCH_CYCLE_FAILED");
        } finally {
            running.set(false);
            if (reschedule || wakeRequested.get()) {
                wakeRequested.set(true);
                startIfIdle();
            }
        }
    }

    private void drainWorker(
            AtomicInteger tickets,
            AtomicInteger processed,
            long deadline
    ) {
        while (System.nanoTime() < deadline) {
            if (tickets.getAndDecrement() <= 0) return;
            AiJobWorker.RunOutcome outcome;
            try {
                outcome = worker.runOne();
            } catch (RuntimeException failure) {
                log.error(
                        "event=coaching_dispatch_worker_failed "
                                + "errorCode=WORKER_INVOCATION_FAILED"
                );
                return;
            }
            if (outcome == AiJobWorker.RunOutcome.NO_JOB) return;
            processed.incrementAndGet();
        }
    }

    boolean isRunning() {
        return running.get();
    }
}
