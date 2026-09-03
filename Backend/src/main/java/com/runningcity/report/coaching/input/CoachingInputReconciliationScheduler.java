package com.runningcity.report.coaching.input;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
        prefix = "runningcity.coaching-input.reconciliation",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class CoachingInputReconciliationScheduler {
    private final CoachingInputReconciler reconciler;

    @Scheduled(
            fixedDelayString = "${runningcity.coaching-input.reconciliation.poll-interval:30000}",
            initialDelayString = "${runningcity.coaching-input.reconciliation.initial-delay:30000}"
    )
    public void reconcileOne() {
        try {
            reconciler.reconcileOne();
        } catch (CoachingInputFreezeException exception) {
            log.error("event=coaching_input_reconciliation_failed errorCode=INVARIANT_FAILURE");
        } catch (RuntimeException exception) {
            log.error("event=coaching_input_reconciliation_failed errorCode=RECONCILIATION_TRANSACTION_FAILED");
        }
    }
}
