package com.runningcity.report.coaching.readiness;

import java.time.Instant;
import java.util.Objects;

public record CoachingReadinessSource(
        long ownerUserId,
        long sessionId,
        short sourceFinishSchemaVersion,
        String sourceFinishSha256,
        long distanceSnapshotId,
        String distanceSnapshotContractVersion,
        String reflectionTerminalReason,
        Instant reflectionTerminalAt,
        Integer terminalReflectionVersionNo,
        Instant terminalReflectionUpdatedAt,
        String readinessContractVersion
) {
    public CoachingReadinessSource {
        Objects.requireNonNull(sourceFinishSha256, "sourceFinishSha256 must not be null");
        Objects.requireNonNull(
                distanceSnapshotContractVersion,
                "distanceSnapshotContractVersion must not be null"
        );
        Objects.requireNonNull(reflectionTerminalReason, "reflectionTerminalReason must not be null");
        Objects.requireNonNull(reflectionTerminalAt, "reflectionTerminalAt must not be null");
        Objects.requireNonNull(readinessContractVersion, "readinessContractVersion must not be null");
    }

    public boolean hasSamePayload(CoachingReadinessSourceSet existing) {
        return ownerUserId == existing.ownerUserId()
                && sessionId == existing.sessionId()
                && sourceFinishSchemaVersion == existing.sourceFinishSchemaVersion()
                && sourceFinishSha256.equals(existing.sourceFinishSha256())
                && distanceSnapshotId == existing.distanceSnapshotId()
                && distanceSnapshotContractVersion.equals(
                        existing.distanceSnapshotContractVersion()
                )
                && reflectionTerminalReason.equals(existing.reflectionTerminalReason())
                && reflectionTerminalAt.equals(existing.reflectionTerminalAt())
                && Objects.equals(
                        terminalReflectionVersionNo,
                        existing.terminalReflectionVersionNo()
                )
                && Objects.equals(
                        terminalReflectionUpdatedAt,
                        existing.terminalReflectionUpdatedAt()
                )
                && readinessContractVersion.equals(existing.readinessContractVersion());
    }
}
