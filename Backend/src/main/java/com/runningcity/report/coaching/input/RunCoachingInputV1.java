package com.runningcity.report.coaching.input;

import com.runningcity.report.coaching.envelope.DistanceEnvelopeResult;

import java.time.Instant;
import java.util.Objects;

public record RunCoachingInputV1(
        int schemaVersion,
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
        DistanceEnvelopeResult envelope,
        PriorEvaluation priorEvaluation
) {
    public static final String INPUT_KIND = "RUN_COACHING_V1";
    public static final int LEGACY_SCHEMA_VERSION = 1;
    public static final int SCHEMA_VERSION = 2;
    public static final String PROFILE_GOAL_STATE = "NOT_APPLICABLE";

    public RunCoachingInputV1 {
        if (schemaVersion != LEGACY_SCHEMA_VERSION && schemaVersion != SCHEMA_VERSION) {
            throw new IllegalArgumentException("unsupported coaching input schema");
        }
        Objects.requireNonNull(runStartedAt, "runStartedAt");
        Objects.requireNonNull(sourceFinishSha256, "sourceFinishSha256");
        Objects.requireNonNull(distanceSnapshotContractVersion, "distanceSnapshotContractVersion");
        Objects.requireNonNull(distanceStatus, "distanceStatus");
        Objects.requireNonNull(distanceReason, "distanceReason");
        Objects.requireNonNull(readinessContractVersion, "readinessContractVersion");
        Objects.requireNonNull(reflection, "reflection");
        Objects.requireNonNull(anchor, "anchor");
        Objects.requireNonNull(envelope, "envelope");
        Objects.requireNonNull(priorEvaluation, "priorEvaluation");
        if (schemaVersion == LEGACY_SCHEMA_VERSION
                && priorEvaluation.state() != PriorEvaluation.State.NOT_APPLICABLE) {
            throw new IllegalArgumentException("schema one cannot carry prior evaluation");
        }
        if (distanceStatus == DistanceStatus.AVAILABLE && distanceMetres == null) {
            throw new IllegalArgumentException("available distance requires metres");
        }
        if (distanceStatus != DistanceStatus.AVAILABLE && distanceMetres != null) {
            throw new IllegalArgumentException("unavailable distance cannot carry metres");
        }
    }

    public RunCoachingInputV1(
            long ownerUserId, long sourceSessionId, long sourceSetId,
            Instant runStartedAt, short sourceFinishSchemaVersion,
            String sourceFinishSha256, long distanceSnapshotId,
            String distanceSnapshotContractVersion, DistanceStatus distanceStatus,
            String distanceReason, Long distanceMetres,
            String readinessContractVersion, Reflection reflection,
            Anchor anchor, DistanceEnvelopeResult envelope
    ) {
        this(LEGACY_SCHEMA_VERSION, ownerUserId, sourceSessionId, sourceSetId,
                runStartedAt, sourceFinishSchemaVersion, sourceFinishSha256,
                distanceSnapshotId, distanceSnapshotContractVersion,
                distanceStatus, distanceReason, distanceMetres,
                readinessContractVersion, reflection, anchor, envelope,
                PriorEvaluation.notApplicable());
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

    public record PriorEvaluation(
            State state,
            Long evaluationId,
            Long missionId,
            String evaluatorVersion,
            String criteriaVersion,
            String criteriaSha256,
            String metric,
            String operator,
            String unit,
            Long targetMetres,
            String outcome,
            String reason,
            Boolean completionApplied
    ) {
        public PriorEvaluation {
            Objects.requireNonNull(state, "state");
            boolean complete = evaluationId != null && missionId != null
                    && evaluatorVersion != null && criteriaVersion != null
                    && criteriaSha256 != null && metric != null && operator != null
                    && unit != null && targetMetres != null && outcome != null
                    && reason != null && completionApplied != null;
            if ((state == State.EVALUATED) != complete) {
                throw new IllegalArgumentException("prior evaluation shape mismatch");
            }
        }

        public static PriorEvaluation notApplicable() {
            return new PriorEvaluation(
                    State.NOT_APPLICABLE, null, null, null, null, null,
                    null, null, null, null, null, null, null
            );
        }

        public enum State { NOT_APPLICABLE, EVALUATED }
    }
}
