package com.runningcity.report.coaching.evaluation;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
        prefix = "runningcity.coaching.evaluation-reconciliation",
        name = "enabled", havingValue = "true", matchIfMissing = true
)
public class MissionEvaluationReconciliationScheduler {
    private final MissionEvaluationReconciler reconciler;

    @Scheduled(
            fixedDelayString = "${runningcity.coaching.evaluation-reconciliation.poll-interval:30000}",
            initialDelayString = "${runningcity.coaching.evaluation-reconciliation.initial-delay:30000}"
    )
    public void reconcileOne() {
        try {
            reconciler.reconcileOne();
        } catch (MissionEvaluationException exception) {
            log.error("event=mission_evaluation_reconciliation_failed errorCode={}",
                    exception.getErrorCode());
        } catch (RuntimeException exception) {
            log.error("event=mission_evaluation_reconciliation_failed errorCode=TRANSACTION_FAILED");
        }
    }
}
