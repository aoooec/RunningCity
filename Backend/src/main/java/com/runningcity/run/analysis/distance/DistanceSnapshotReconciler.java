package com.runningcity.run.analysis.distance;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
@RequiredArgsConstructor
public class DistanceSnapshotReconciler {

    private final DistanceSnapshotRepository repository;
    private final DistanceSnapshotMaterializer materializer;

    @Transactional
    public ReconciliationOutcome reconcileOne() {
        Optional<DistanceSnapshotSource> source =
                repository.claimNextMissingAfterActivation(
                        DistanceSnapshotMaterializer.CONTRACT_VERSION
                );
        if (source.isEmpty()) {
            return ReconciliationOutcome.NO_CANDIDATE;
        }

        materializer.materializeClaimed(source.get());
        return ReconciliationOutcome.MATERIALIZED;
    }

    public enum ReconciliationOutcome {
        MATERIALIZED,
        NO_CANDIDATE
    }
}
