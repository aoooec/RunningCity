package com.runningcity.report.coaching.config;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
public class CoachingJobReadyWakeListener {
    private final ObjectProvider<CoachingJobDispatcher> dispatchers;

    @TransactionalEventListener(
            phase = TransactionPhase.AFTER_COMMIT,
            fallbackExecution = true
    )
    public void afterCommittedJob(CoachingJobReadyEvent ignored) {
        dispatchers.ifAvailable(CoachingJobDispatcher::wake);
    }
}
