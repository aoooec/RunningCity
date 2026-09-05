package com.runningcity.report.coaching.config;

import com.runningcity.report.job.service.AiJobRecoveryScheduler;
import com.runningcity.report.job.service.AiJobWorker;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.time.Instant;

public final class CoachingAiRuntime {
    private final AiJobRecoveryScheduler recoveryScheduler;
    private final AiJobWorker worker;
    private final Clock clock;

    public CoachingAiRuntime(
            AiJobRecoveryScheduler recoveryScheduler,
            AiJobWorker worker,
            Clock clock
    ) {
        this.recoveryScheduler = recoveryScheduler;
        this.worker = worker;
        this.clock = clock;
    }

    @Scheduled(
            fixedDelayString = "${runningcity.coaching.worker.poll-interval:30000}",
            initialDelayString = "${runningcity.coaching.worker.poll-interval:30000}"
    )
    public void poll() {
        Instant now = clock.instant();
        recoveryScheduler.recoverExpiredCoachingLeases(now);
        recoveryScheduler.releaseDueCoachingRetries(now);
        worker.runOne();
    }
}
