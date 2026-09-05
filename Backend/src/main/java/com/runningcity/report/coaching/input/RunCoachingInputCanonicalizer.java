package com.runningcity.report.coaching.input;

import com.runningcity.report.coaching.envelope.DistanceEnvelopeResult;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;

public final class RunCoachingInputCanonicalizer {
    private RunCoachingInputCanonicalizer() {
    }

    public static CanonicalInput canonicalize(RunCoachingInputV1 input) {
        var anchor = input.anchor();
        var reflection = input.reflection();
        var envelope = input.envelope();
        String json = "{" +
                "\"anchor\":{" +
                "\"distance_metres\":" + nullableLong(anchor.distanceMetres()) + "," +
                "\"distance_snapshot_contract_version\":" + nullableString(anchor.distanceSnapshotContractVersion()) + "," +
                "\"distance_snapshot_id\":" + nullableLong(anchor.distanceSnapshotId()) + "," +
                "\"run_started_at_epoch_micros\":" + nullableInstant(anchor.runStartedAt()) + "," +
                "\"source_finish_schema_version\":" + nullableShort(anchor.sourceFinishSchemaVersion()) + "," +
                "\"source_finish_sha256\":" + nullableString(anchor.sourceFinishSha256()) + "," +
                "\"source_session_id\":" + nullableLong(anchor.sourceSessionId()) + "," +
                "\"state\":\"" + anchor.state() + "\"}," +
                "\"current\":{" +
                "\"distance_metres\":" + nullableLong(input.distanceMetres()) + "," +
                "\"distance_reason\":\"" + input.distanceReason() + "\"," +
                "\"distance_snapshot_contract_version\":\"" + input.distanceSnapshotContractVersion() + "\"," +
                "\"distance_snapshot_id\":" + input.distanceSnapshotId() + "," +
                "\"distance_status\":\"" + input.distanceStatus() + "\"," +
                "\"readiness_contract_version\":\"" + input.readinessContractVersion() + "\"," +
                "\"reflection_terminal_at_epoch_micros\":" + epochMicros(reflection.terminalAt()) + "," +
                "\"run_started_at_epoch_micros\":" + epochMicros(input.runStartedAt()) + "," +
                "\"source_finish_schema_version\":" + input.sourceFinishSchemaVersion() + "," +
                "\"source_finish_sha256\":\"" + input.sourceFinishSha256() + "\"," +
                "\"source_session_id\":" + input.sourceSessionId() + "," +
                "\"source_set_id\":" + input.sourceSetId() + "}," +
                envelopeJson(envelope) + "," +
                "\"input_kind\":\"" + RunCoachingInputV1.INPUT_KIND + "\"," +
                priorEvaluationJson(input) +
                "\"profile_goal\":\"" + RunCoachingInputV1.PROFILE_GOAL_STATE + "\"," +
                "\"reflection\":{" +
                "\"perceived_effort\":" + nullableInteger(reflection.perceivedEffort()) + "," +
                "\"satisfaction\":" + nullableInteger(reflection.satisfaction()) + "," +
                "\"terminal_reason\":\"" + reflection.terminalReason() + "\"," +
                "\"updated_at_epoch_micros\":" + nullableInstant(reflection.updatedAt()) + "," +
                "\"version_no\":" + nullableInteger(reflection.versionNo()) + "}," +
                "\"schema_version\":" + input.schemaVersion() + "}";
        return new CanonicalInput(json, sha256(json.getBytes(StandardCharsets.UTF_8)));
    }

    private static String priorEvaluationJson(RunCoachingInputV1 input) {
        if (input.schemaVersion() == RunCoachingInputV1.LEGACY_SCHEMA_VERSION) {
            return "";
        }
        RunCoachingInputV1.PriorEvaluation value = input.priorEvaluation();
        return "\"prior_evaluation\":{" +
                "\"completion_applied\":" + nullableBoolean(value.completionApplied()) + "," +
                "\"criteria_sha256\":" + nullableString(value.criteriaSha256()) + "," +
                "\"criteria_version\":" + nullableString(value.criteriaVersion()) + "," +
                "\"evaluation_id\":" + nullableLong(value.evaluationId()) + "," +
                "\"evaluator_version\":" + nullableString(value.evaluatorVersion()) + "," +
                "\"metric\":" + nullableString(value.metric()) + "," +
                "\"mission_id\":" + nullableLong(value.missionId()) + "," +
                "\"operator\":" + nullableString(value.operator()) + "," +
                "\"outcome\":" + nullableString(value.outcome()) + "," +
                "\"reason\":" + nullableString(value.reason()) + "," +
                "\"state\":\"" + value.state() + "\"," +
                "\"target_metres\":" + nullableLong(value.targetMetres()) + "," +
                "\"unit\":" + nullableString(value.unit()) + "},";
    }

    private static String envelopeJson(DistanceEnvelopeResult result) {
        return "\"envelope\":{" +
                "\"decision_kind\":\"" + result.decisionKind() + "\"," +
                "\"direction\":\"" + result.direction() + "\"," +
                "\"inclusive_lower_bound_metres\":" + nullableLong(result.inclusiveLowerBoundMetres()) + "," +
                "\"inclusive_upper_bound_metres\":" + nullableLong(result.inclusiveUpperBoundMetres()) + "," +
                "\"metric\":\"" + result.metric() + "\"," +
                "\"no_proposal_reason\":" + nullableEnum(result.noProposalReason()) + "," +
                "\"operator\":\"" + result.operator() + "\"," +
                "\"policy_version\":\"" + result.policyVersion() + "\"," +
                "\"target_grid_metres\":" + result.targetGridMetres() + "," +
                "\"unit\":\"" + result.unit() + "\"}";
    }

    private static long epochMicros(Instant value) {
        if (value.getNano() % 1_000 != 0) {
            throw new IllegalArgumentException("timestamp must be microsecond-aligned");
        }
        return Math.addExact(Math.multiplyExact(value.getEpochSecond(), 1_000_000L),
                value.getNano() / 1_000L);
    }

    private static String nullableInstant(Instant value) {
        return value == null ? "null" : Long.toString(epochMicros(value));
    }

    private static String nullableLong(Long value) { return value == null ? "null" : value.toString(); }
    private static String nullableInteger(Integer value) { return value == null ? "null" : value.toString(); }
    private static String nullableShort(Short value) { return value == null ? "null" : value.toString(); }
    private static String nullableBoolean(Boolean value) { return value == null ? "null" : value.toString(); }
    private static String nullableString(String value) { return value == null ? "null" : "\"" + value + "\""; }
    private static String nullableEnum(Enum<?> value) { return value == null ? "null" : "\"" + value + "\""; }

    private static String sha256(byte[] value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 is unavailable", impossible);
        }
    }

    public record CanonicalInput(String text, String sha256) {
    }
}
