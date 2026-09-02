package com.runningcity.run.analysis.distance;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(
        prefix = "runningcity.distance-snapshot.reconciliation",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class DistanceSnapshotReconciliationScheduler {

    private final DistanceSnapshotReconciler reconciler;

    @Scheduled(
            fixedDelayString =
                    "${runningcity.distance-snapshot.reconciliation.poll-interval:30000}",
            initialDelayString =
                    "${runningcity.distance-snapshot.reconciliation.initial-delay:30000}"
    )
    public void reconcileOne() {
        try {
            reconciler.reconcileOne();
        } catch (DistanceSnapshotMaterializationException exception) {
            log.error(
                    "event=distance_snapshot_reconciliation_failed errorCode={}",
                    exception.getErrorCode()
            );
        } catch (RuntimeException exception) {
            log.error(
                    "event=distance_snapshot_reconciliation_failed "
                            + "errorCode=RECONCILIATION_TRANSACTION_FAILED"
            );
        }
    }
}
