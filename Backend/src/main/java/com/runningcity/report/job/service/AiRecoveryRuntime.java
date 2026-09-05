package com.runningcity.report.job.service;

import org.springframework.scheduling.annotation.Scheduled;

import java.time.Clock;
import java.time.Instant;

public final class AiRecoveryRuntime {
    private final AiJobRecoveryScheduler recoveryScheduler;
    private final AiJobWorker worker;
    private final Clock clock;

    public AiRecoveryRuntime(
            AiJobRecoveryScheduler recoveryScheduler,
            AiJobWorker worker,
            Clock clock
    ) {
        this.recoveryScheduler = recoveryScheduler;
        this.worker = worker;
        this.clock = clock;
    }

    @Scheduled(
            fixedDelayString = "${runningcity.ai.recovery.poll-interval}",
            initialDelayString = "${runningcity.ai.recovery.poll-interval}"
    )
    public void poll() {
        Instant now = clock.instant();
        recoveryScheduler.recoverExpiredLegacyLeases(now);
        recoveryScheduler.releaseDueLegacyRetries(now);
        worker.runOne();
    }
}
