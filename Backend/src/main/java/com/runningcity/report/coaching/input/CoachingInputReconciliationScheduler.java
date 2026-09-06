package com.runningcity.report.coaching.input;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@ConditionalOnProperty(
        prefix = "runningcity.coaching-input.reconciliation",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class CoachingInputReconciliationScheduler {
    private final CoachingInputReconciler reconciler;
    private final int batchSize;

    public CoachingInputReconciliationScheduler(CoachingInputReconciler reconciler) {
        this(reconciler, 32);
    }

    @Autowired
    public CoachingInputReconciliationScheduler(
            CoachingInputReconciler reconciler,
            @Value("${runningcity.coaching-input.reconciliation.batch-size:32}") int batchSize
    ) {
        if (batchSize < 1 || batchSize > 1_000) {
            throw new IllegalArgumentException("input batchSize must be between 1 and 1000");
        }
        this.reconciler = reconciler;
        this.batchSize = batchSize;
    }

    @Scheduled(
            fixedDelayString = "${runningcity.coaching-input.reconciliation.poll-interval:30000}",
            initialDelayString = "${runningcity.coaching-input.reconciliation.initial-delay:30000}"
    )
    public void reconcileOne() {
        try {
            for (int index = 0; index < batchSize; index++) {
                CoachingInputReconciler.ReconciliationOutcome outcome =
                        reconciler.reconcileOne();
                if (outcome == CoachingInputReconciler.ReconciliationOutcome.NO_CANDIDATE
                        || outcome
                        == CoachingInputReconciler.ReconciliationOutcome.INCOMPLETE_SOURCE) {
                    return;
                }
            }
        } catch (CoachingInputFreezeException exception) {
            log.error("event=coaching_input_reconciliation_failed errorCode=INVARIANT_FAILURE");
        } catch (RuntimeException exception) {
            log.error("event=coaching_input_reconciliation_failed errorCode=RECONCILIATION_TRANSACTION_FAILED");
        }
    }
}
