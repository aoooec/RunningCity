package com.runningcity.report.coaching.config;

import org.springframework.scheduling.annotation.Scheduled;

public final class CoachingAiRuntime {
    private final CoachingJobDispatcher dispatcher;

    public CoachingAiRuntime(CoachingJobDispatcher dispatcher) {
        this.dispatcher = dispatcher;
    }

    @Scheduled(
            fixedDelayString = "${runningcity.coaching.worker.poll-interval:30000}",
            initialDelayString = "${runningcity.coaching.worker.poll-interval:30000}"
    )
    public void poll() {
        dispatcher.wake();
    }
}
