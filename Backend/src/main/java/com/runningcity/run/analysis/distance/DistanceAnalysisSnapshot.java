package com.runningcity.run.analysis.distance;

import java.time.Instant;
import java.util.Objects;

public record DistanceAnalysisSnapshot(
        long snapshotId,
        long sourceSessionId,
        long ownerUserId,
        String sourceRunType,
        String sourceDeviceType,
        short sourceFinishSchemaVersion,
        String sourceFinishSha256,
        String snapshotContractVersion,
        DistanceFact.Source source,
        DistanceFact.Unit unit,
        DistanceFact.Status status,
        Long canonicalMetres,
        DistanceFact.Reason reason,
        Instant calculatedAt
) {
    public DistanceAnalysisSnapshot {
        Objects.requireNonNull(sourceRunType, "sourceRunType must not be null");
        Objects.requireNonNull(sourceDeviceType, "sourceDeviceType must not be null");
        Objects.requireNonNull(sourceFinishSha256, "sourceFinishSha256 must not be null");
        Objects.requireNonNull(snapshotContractVersion, "snapshotContractVersion must not be null");
        Objects.requireNonNull(source, "source must not be null");
        Objects.requireNonNull(unit, "unit must not be null");
        Objects.requireNonNull(status, "status must not be null");
        Objects.requireNonNull(reason, "reason must not be null");
        Objects.requireNonNull(calculatedAt, "calculatedAt must not be null");

        new DistanceFact(source, unit, status, canonicalMetres, reason);
    }

    public boolean hasSamePayload(
            DistanceSnapshotSource expectedSource,
            String expectedContractVersion,
            DistanceFact expectedFact
    ) {
        return sourceSessionId == expectedSource.sessionId()
                && ownerUserId == expectedSource.ownerUserId()
                && sourceRunType.equals(expectedSource.runType())
                && sourceDeviceType.equals(expectedSource.deviceType())
                && sourceFinishSchemaVersion == expectedSource.finishSchemaVersion()
                && sourceFinishSha256.equals(expectedSource.finishSha256())
                && snapshotContractVersion.equals(expectedContractVersion)
                && source == expectedFact.source()
                && unit == expectedFact.unit()
                && status == expectedFact.status()
                && Objects.equals(canonicalMetres, expectedFact.canonicalMetres())
                && reason == expectedFact.reason();
    }
}
