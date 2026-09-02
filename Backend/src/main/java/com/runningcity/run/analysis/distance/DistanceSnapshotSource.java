package com.runningcity.run.analysis.distance;

import java.util.Objects;

public record DistanceSnapshotSource(
        long sessionId,
        long ownerUserId,
        String runType,
        String deviceType,
        short finishSchemaVersion,
        String finishSha256,
        Double routeLengthMetres
) {
    public DistanceSnapshotSource {
        Objects.requireNonNull(runType, "runType must not be null");
        Objects.requireNonNull(deviceType, "deviceType must not be null");
        Objects.requireNonNull(finishSha256, "finishSha256 must not be null");
    }
}
