package com.runningcity.run.analysis.distance;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
@RequiredArgsConstructor
public class DistanceSnapshotMaterializer {

    public static final String CONTRACT_VERSION = "RCV2-DISTANCE-SNAPSHOT-001";

    private final DistanceSnapshotRepository repository;
    private final DistanceFactCanonicalizer canonicalizer = new DistanceFactCanonicalizer();

    @Transactional(propagation = Propagation.REQUIRED)
    public Optional<DistanceAnalysisSnapshot> materialize(long sessionId) {
        Optional<DistanceSnapshotSource> source = repository.findEligibleSource(sessionId);
        if (source.isEmpty()) {
            return Optional.empty();
        }

        return Optional.of(materializeWithinTransaction(source.get()));
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public DistanceAnalysisSnapshot materializeClaimed(DistanceSnapshotSource source) {
        return materializeWithinTransaction(source);
    }

    private DistanceAnalysisSnapshot materializeWithinTransaction(
            DistanceSnapshotSource source
    ) {
        DistanceFact fact = canonicalizer.canonicalize(source.routeLengthMetres());
        Optional<DistanceAnalysisSnapshot> inserted = repository.insert(
                source, CONTRACT_VERSION, fact
        );
        if (inserted.isPresent()) {
            return inserted.get();
        }

        DistanceAnalysisSnapshot existing = repository
                .findByIdentity(source, CONTRACT_VERSION)
                .orElseThrow(() -> new DistanceSnapshotMaterializationException(
                        DistanceSnapshotMaterializationException.ErrorCode.CONFLICT_ROW_NOT_VISIBLE
                ));
        if (!existing.hasSamePayload(source, CONTRACT_VERSION, fact)) {
            throw new DistanceSnapshotMaterializationException(
                    DistanceSnapshotMaterializationException.ErrorCode.CONFLICT_PAYLOAD_MISMATCH
            );
        }
        return existing;
    }
}
