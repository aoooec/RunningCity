package com.runningcity.report.coaching.readiness;

import java.time.Instant;

public record CoachingReadinessSourceSet(
        long sourceSetId,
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
        String readinessContractVersion,
        Instant readyAt
) {
}
