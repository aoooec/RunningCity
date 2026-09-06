package com.runningcity.report.coaching.readiness;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@ConditionalOnProperty(
        prefix = "runningcity.coaching-readiness.reconciliation",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class CoachingReadinessReconciliationScheduler {
    private final CoachingReadinessReconciler reconciler;
    private final int batchSize;
    private CoachingReadinessReconciler.Preference nextPreference =
            CoachingReadinessReconciler.Preference.MISSING_REFLECTION_WAIT;

    public CoachingReadinessReconciliationScheduler(CoachingReadinessReconciler reconciler) {
        this(reconciler, 32);
    }

    @Autowired
    public CoachingReadinessReconciliationScheduler(
            CoachingReadinessReconciler reconciler,
            @Value("${runningcity.coaching-readiness.reconciliation.batch-size:32}")
            int batchSize
    ) {
        if (batchSize < 1 || batchSize > 1_000) {
            throw new IllegalArgumentException("readiness batchSize must be between 1 and 1000");
        }
        this.reconciler = reconciler;
        this.batchSize = batchSize;
    }

    @Scheduled(
            fixedDelayString =
                    "${runningcity.coaching-readiness.reconciliation.poll-interval:30000}",
            initialDelayString =
                    "${runningcity.coaching-readiness.reconciliation.initial-delay:30000}"
    )
    public synchronized void reconcileOne() {
        try {
            for (int index = 0; index < batchSize; index++) {
                CoachingReadinessReconciler.ReconciliationOutcome outcome =
                        reconciler.reconcileOneStartingWith(nextPreference);
                if (outcome == CoachingReadinessReconciler.ReconciliationOutcome.NO_CANDIDATE) {
                    return;
                }
                nextPreference = preferenceAfter(outcome);
            }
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

    private CoachingReadinessReconciler.Preference preferenceAfter(
            CoachingReadinessReconciler.ReconciliationOutcome outcome
    ) {
        return switch (outcome) {
            case REFLECTION_WAIT_STARTED ->
                    CoachingReadinessReconciler.Preference.DUE_REFLECTION_TIMEOUT;
            case REFLECTION_TIMED_OUT ->
                    CoachingReadinessReconciler.Preference.READY_SOURCE;
            case SOURCE_SET_ACTIVATED ->
                    CoachingReadinessReconciler.Preference.MISSING_REFLECTION_WAIT;
            case NO_CANDIDATE -> nextPreference;
        };
    }
}
