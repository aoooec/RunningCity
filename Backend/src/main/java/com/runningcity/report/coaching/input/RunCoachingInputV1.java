package com.runningcity.report.coaching.input;

import com.runningcity.report.coaching.envelope.DistanceEnvelopeResult;

import java.time.Instant;
import java.util.Objects;

public record RunCoachingInputV1(
        long ownerUserId,
        long sourceSessionId,
        long sourceSetId,
        Instant runStartedAt,
        short sourceFinishSchemaVersion,
        String sourceFinishSha256,
        long distanceSnapshotId,
        String distanceSnapshotContractVersion,
        DistanceStatus distanceStatus,
        String distanceReason,
        Long distanceMetres,
        String readinessContractVersion,
        Reflection reflection,
        Anchor anchor,
        DistanceEnvelopeResult envelope
) {
    public static final String INPUT_KIND = "RUN_COACHING_V1";
    public static final int SCHEMA_VERSION = 1;
    public static final String PROFILE_GOAL_STATE = "NOT_APPLICABLE";

    public RunCoachingInputV1 {
        Objects.requireNonNull(runStartedAt, "runStartedAt");
        Objects.requireNonNull(sourceFinishSha256, "sourceFinishSha256");
        Objects.requireNonNull(distanceSnapshotContractVersion, "distanceSnapshotContractVersion");
        Objects.requireNonNull(distanceStatus, "distanceStatus");
        Objects.requireNonNull(distanceReason, "distanceReason");
        Objects.requireNonNull(readinessContractVersion, "readinessContractVersion");
        Objects.requireNonNull(reflection, "reflection");
        Objects.requireNonNull(anchor, "anchor");
        Objects.requireNonNull(envelope, "envelope");
        if (distanceStatus == DistanceStatus.AVAILABLE && distanceMetres == null) {
            throw new IllegalArgumentException("available distance requires metres");
        }
        if (distanceStatus != DistanceStatus.AVAILABLE && distanceMetres != null) {
            throw new IllegalArgumentException("unavailable distance cannot carry metres");
        }
    }

    public enum DistanceStatus {
        AVAILABLE, MISSING, INVALID
    }

    public record Reflection(
            String terminalReason,
            Instant terminalAt,
            Integer versionNo,
            Instant updatedAt,
            Integer perceivedEffort,
            Integer satisfaction
    ) {
        public Reflection {
            Objects.requireNonNull(terminalReason, "terminalReason");
            Objects.requireNonNull(terminalAt, "terminalAt");
            if ("SUBMITTED".equals(terminalReason)) {
                if (versionNo == null || versionNo != 1 || updatedAt == null
                        || perceivedEffort == null || satisfaction == null) {
                    throw new IllegalArgumentException("submitted reflection must be version one");
                }
            } else if (versionNo != null || updatedAt != null || perceivedEffort != null
                    || satisfaction != null) {
                throw new IllegalArgumentException("non-submitted reflection cannot carry values");
            }
        }
    }

    public record Anchor(
            State state,
            Long sourceSessionId,
            Instant runStartedAt,
            Short sourceFinishSchemaVersion,
            String sourceFinishSha256,
            Long distanceSnapshotId,
            String distanceSnapshotContractVersion,
            Long distanceMetres
    ) {
        public Anchor {
            Objects.requireNonNull(state, "state");
            if (state == State.SELECTED) {
                if (sourceSessionId == null || runStartedAt == null
                        || sourceFinishSchemaVersion == null || sourceFinishSha256 == null
                        || distanceSnapshotId == null || distanceSnapshotContractVersion == null
                        || distanceMetres == null || distanceMetres < 0) {
                    throw new IllegalArgumentException("selected anchor requires full identity");
                }
            } else if (sourceSessionId != null || runStartedAt != null
                    || sourceFinishSchemaVersion != null || sourceFinishSha256 != null
                    || distanceSnapshotId != null || distanceSnapshotContractVersion != null
                    || distanceMetres != null) {
                throw new IllegalArgumentException("non-selected anchor cannot carry values");
            }
        }

        public static Anchor notApplicable() {
            return new Anchor(State.NOT_APPLICABLE, null, null, null, null, null, null, null);
        }

        public static Anchor noneInWindow() {
            return new Anchor(State.NONE_IN_WINDOW, null, null, null, null, null, null, null);
        }

        public enum State {
            NOT_APPLICABLE, NONE_IN_WINDOW, SELECTED
        }
    }
}
