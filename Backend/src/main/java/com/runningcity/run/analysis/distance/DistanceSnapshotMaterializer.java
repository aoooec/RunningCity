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

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Optional<DistanceAnalysisSnapshot> materialize(long sessionId) {
        Optional<DistanceSnapshotSource> source = repository.findEligibleSource(sessionId);
        if (source.isEmpty()) {
            return Optional.empty();
        }

        DistanceFact fact = canonicalizer.canonicalize(source.get().routeLengthMetres());
        Optional<DistanceAnalysisSnapshot> inserted = repository.insert(
                source.get(), CONTRACT_VERSION, fact
        );
        if (inserted.isPresent()) {
            return inserted;
        }

        DistanceAnalysisSnapshot existing = repository
                .findByIdentity(source.get(), CONTRACT_VERSION)
                .orElseThrow(() -> new DistanceSnapshotMaterializationException(
                        DistanceSnapshotMaterializationException.ErrorCode.CONFLICT_ROW_NOT_VISIBLE
                ));
        if (!existing.hasSamePayload(source.get(), CONTRACT_VERSION, fact)) {
            throw new DistanceSnapshotMaterializationException(
                    DistanceSnapshotMaterializationException.ErrorCode.CONFLICT_PAYLOAD_MISMATCH
            );
        }
        return Optional.of(existing);
    }
}
