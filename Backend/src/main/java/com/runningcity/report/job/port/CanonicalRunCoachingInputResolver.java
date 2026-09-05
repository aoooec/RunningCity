package com.runningcity.report.job.port;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.runningcity.report.coaching.envelope.DistanceEnvelopeResult;
import com.runningcity.report.coaching.input.RunCoachingInputCanonicalizer;
import com.runningcity.report.coaching.input.RunCoachingInputV1;

import java.time.Instant;

/** Rebuilds only a self-consistent frozen RUN_COACHING_V1 payload; malformed input fails closed. */
public final class CanonicalRunCoachingInputResolver implements RunCoachingInputResolver {
    private final ObjectMapper json = new ObjectMapper();

    @Override public RunCoachingInputV1 resolve(AiModelRequest request) {
        try {
            if (!"RUN_COACHING_V1".equals(request.inputKind())) throw permanent();
            JsonNode root = json.readTree(request.canonicalPayload());
            int schemaVersion = root.required("schema_version").intValue();
            if (schemaVersion != request.schemaVersion()) throw permanent();
            JsonNode current = root.required("current"), reflection = root.required("reflection");
            JsonNode anchor = root.required("anchor"), envelope = root.required("envelope");
            RunCoachingInputV1.PriorEvaluation priorEvaluation =
                    schemaVersion == RunCoachingInputV1.LEGACY_SCHEMA_VERSION
                            ? RunCoachingInputV1.PriorEvaluation.notApplicable()
                            : priorEvaluation(root.required("prior_evaluation"));
            RunCoachingInputV1 input = new RunCoachingInputV1(
                    schemaVersion, 0L, current.required("source_session_id").longValue(), current.required("source_set_id").longValue(),
                    instant(current.required("run_started_at_epoch_micros")), (short) current.required("source_finish_schema_version").intValue(),
                    current.required("source_finish_sha256").textValue(), current.required("distance_snapshot_id").longValue(),
                    current.required("distance_snapshot_contract_version").textValue(),
                    RunCoachingInputV1.DistanceStatus.valueOf(current.required("distance_status").textValue()),
                    current.required("distance_reason").textValue(), nullableLong(current.get("distance_metres")),
                    current.required("readiness_contract_version").textValue(),
                    new RunCoachingInputV1.Reflection(reflection.required("terminal_reason").textValue(),
                            instant(current.required("reflection_terminal_at_epoch_micros")), nullableInt(reflection.get("version_no")),
                            nullableInstant(reflection.get("updated_at_epoch_micros")), nullableInt(reflection.get("perceived_effort")), nullableInt(reflection.get("satisfaction"))),
                    new RunCoachingInputV1.Anchor(RunCoachingInputV1.Anchor.State.valueOf(anchor.required("state").textValue()),
                            nullableLong(anchor.get("source_session_id")), nullableInstant(anchor.get("run_started_at_epoch_micros")),
                            nullableShort(anchor.get("source_finish_schema_version")), nullableText(anchor.get("source_finish_sha256")),
                            nullableLong(anchor.get("distance_snapshot_id")), nullableText(anchor.get("distance_snapshot_contract_version")), nullableLong(anchor.get("distance_metres"))),
                    new DistanceEnvelopeResult(envelope.required("policy_version").textValue(),
                            DistanceEnvelopeResult.DecisionKind.valueOf(envelope.required("decision_kind").textValue()),
                            DistanceEnvelopeResult.Direction.valueOf(envelope.required("direction").textValue()),
                            DistanceEnvelopeResult.Metric.valueOf(envelope.required("metric").textValue()),
                            DistanceEnvelopeResult.Unit.valueOf(envelope.required("unit").textValue()),
                            DistanceEnvelopeResult.Operator.valueOf(envelope.required("operator").textValue()),
                            envelope.required("target_grid_metres").longValue(), nullableLong(envelope.get("inclusive_lower_bound_metres")),
                            nullableLong(envelope.get("inclusive_upper_bound_metres")), nullableEnum(envelope.get("no_proposal_reason"))),
                    priorEvaluation);
            var canonical = RunCoachingInputCanonicalizer.canonicalize(input);
            if (!canonical.sha256().equals(request.canonicalSha256())) throw permanent();
            return input;
        } catch (Exception ignored) { throw permanent(); }
    }
    private static AiModelFailure permanent() { return new AiModelFailure(AiModelFailure.Kind.PERMANENT); }
    private static Instant instant(JsonNode n) { return Instant.ofEpochSecond(n.longValue() / 1_000_000L, (n.longValue() % 1_000_000L) * 1_000L); }
    private static Instant nullableInstant(JsonNode n) { return n == null || n.isNull() ? null : instant(n); }
    private static Long nullableLong(JsonNode n) { return n == null || n.isNull() ? null : n.longValue(); }
    private static Integer nullableInt(JsonNode n) { return n == null || n.isNull() ? null : n.intValue(); }
    private static Short nullableShort(JsonNode n) { return n == null || n.isNull() ? null : (short) n.intValue(); }
    private static String nullableText(JsonNode n) { return n == null || n.isNull() ? null : n.textValue(); }
    private static DistanceEnvelopeResult.NoProposalReason nullableEnum(JsonNode n) { return n == null || n.isNull() ? null : DistanceEnvelopeResult.NoProposalReason.valueOf(n.textValue()); }
    private static Boolean nullableBoolean(JsonNode n) { return n == null || n.isNull() ? null : n.booleanValue(); }
    private static RunCoachingInputV1.PriorEvaluation priorEvaluation(JsonNode value) {
        return new RunCoachingInputV1.PriorEvaluation(
                RunCoachingInputV1.PriorEvaluation.State.valueOf(value.required("state").textValue()),
                nullableLong(value.get("evaluation_id")), nullableLong(value.get("mission_id")),
                nullableText(value.get("evaluator_version")), nullableText(value.get("criteria_version")),
                nullableText(value.get("criteria_sha256")), nullableText(value.get("metric")),
                nullableText(value.get("operator")), nullableText(value.get("unit")),
                nullableLong(value.get("target_metres")), nullableText(value.get("outcome")),
                nullableText(value.get("reason")), nullableBoolean(value.get("completion_applied"))
        );
    }
}
