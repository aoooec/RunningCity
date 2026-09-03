package com.runningcity.report.coaching.readiness;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
        prefix = "runningcity.coaching-readiness.reconciliation",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class CoachingReadinessReconciliationScheduler {
    private final CoachingReadinessReconciler reconciler;

    @Scheduled(
            fixedDelayString =
                    "${runningcity.coaching-readiness.reconciliation.poll-interval:30000}",
            initialDelayString =
                    "${runningcity.coaching-readiness.reconciliation.initial-delay:30000}"
    )
    public void reconcileOne() {
        try {
            reconciler.reconcileOne();
        } catch (CoachingReadinessActivationException exception) {
            log.error(
                    "event=coaching_readiness_reconciliation_failed errorCode={}",
                    exception.getErrorCode()
            );
        } catch (RuntimeException exception) {
            log.error(
                    "event=coaching_readiness_reconciliation_failed "
                            + "errorCode=RECONCILIATION_TRANSACTION_FAILED"
            );
        }
    }
}
