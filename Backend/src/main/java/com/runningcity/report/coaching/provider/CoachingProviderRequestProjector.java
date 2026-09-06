package com.runningcity.report.coaching.provider;

import com.runningcity.report.coaching.input.RunCoachingInputV1;
import com.runningcity.report.coaching.output.RunCoachingOutputV1;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;

/** Projects only the PD-165 allowlist; do not add canonical/source identity fields here. */
public final class CoachingProviderRequestProjector {
    private static final String LEGACY_INSTRUCTION = "Return exactly one Korean RUN_COACHING_RESULT v1 JSON object matching the selected provider schema. Use only supplied facts and allowlisted evidence_refs. For PROPOSAL, obey the server direction, inclusive bounds, and target grid; for REPORT_ONLY, do not propose a target. Do not infer medical or injury advice. Do not add facts.";
    private static final String EVIDENCE_BOUNDED_INSTRUCTION = LEGACY_INSTRUCTION
            + " For every evidence_refs array, including report.evidence_refs and proposal.evidence_refs when present: select only values actually present in available_evidence_refs; include at least 1 and at most 3 values; and do not repeat a value within that array. A value is forbidden when it is absent from available_evidence_refs even if the global schema enum allows it. Validate report.evidence_refs and proposal.evidence_refs independently against all of these rules.";

    public CoachingProviderRequestV1 project(RunCoachingInputV1 input) {
        Objects.requireNonNull(input, "input");
        String json = projectionJson(input);
        boolean current = input.schemaVersion() == RunCoachingInputV1.SCHEMA_VERSION;
        String instruction = current ? EVIDENCE_BOUNDED_INSTRUCTION : LEGACY_INSTRUCTION;
        byte[] bytes = (instruction + "\n" + json).getBytes(StandardCharsets.UTF_8);
        return new CoachingProviderRequestV1(
                current
                        ? CoachingProviderRequestV1.PROMPT_VERSION_3
                        : CoachingProviderRequestV1.PROMPT_VERSION,
                Integer.toString(input.schemaVersion()),
                bytes,
                sha256(bytes)
        );
    }

    private String projectionJson(RunCoachingInputV1 input) {
        List<RunCoachingOutputV1.EvidenceRef> evidence = availableEvidence(input);
        StringBuilder json = new StringBuilder("{");
        append(json, "request_kind", CoachingProviderRequestV1.REQUEST_KIND).append(',');
        append(json, "schema_version", input.schemaVersion()).append(',');
        append(json, "language", "ko-KR").append(',');
        append(json, "branch", input.envelope().decisionKind() == com.runningcity.report.coaching.envelope.DistanceEnvelopeResult.DecisionKind.ENVELOPE ? "PROPOSAL" : "REPORT_ONLY").append(',');
        json.append("\"current_distance\":{");
        append(json, "status", input.distanceStatus().name());
        if (input.distanceStatus() == RunCoachingInputV1.DistanceStatus.AVAILABLE) {
            json.append(','); append(json, "metres", input.distanceMetres());
        }
        json.append("},\"reflection\":{");
        append(json, "terminal_reason", input.reflection().terminalReason());
        if ("SUBMITTED".equals(input.reflection().terminalReason())) {
            json.append(','); append(json, "perceived_effort", input.reflection().perceivedEffort());
            json.append(','); append(json, "satisfaction", input.reflection().satisfaction());
        }
        json.append("},\"prior_anchor_metres\":");
        if (input.anchor().state() == RunCoachingInputV1.Anchor.State.SELECTED) {
            json.append(input.anchor().distanceMetres());
        } else {
            json.append("null");
        }
        if (input.schemaVersion() == RunCoachingInputV1.SCHEMA_VERSION) {
            json.append(",\"prior_evaluation\":{");
            append(json, "state", input.priorEvaluation().state().name()).append(',');
            append(json, "outcome", input.priorEvaluation().outcome()).append(',');
            append(json, "reason", input.priorEvaluation().reason()).append(',');
            append(json, "target_metres", input.priorEvaluation().targetMetres());
            json.append('}');
        }
        json.append(",\"envelope\":{");
        append(json, "direction", input.envelope().direction().name()).append(',');
        append(json, "inclusive_lower_bound_metres", input.envelope().inclusiveLowerBoundMetres()).append(',');
        append(json, "inclusive_upper_bound_metres", input.envelope().inclusiveUpperBoundMetres()).append(',');
        append(json, "target_grid_metres", input.envelope().targetGridMetres()).append(',');
        append(json, "no_proposal_reason", input.envelope().noProposalReason() == null ? null : input.envelope().noProposalReason().name());
        json.append("},\"available_evidence_refs\":[");
        for (int index = 0; index < evidence.size(); index++) {
            if (index > 0) json.append(',');
            appendString(json, evidence.get(index).name());
        }
        return json.append("]}").toString();
    }

    private List<RunCoachingOutputV1.EvidenceRef> availableEvidence(RunCoachingInputV1 input) {
        List<RunCoachingOutputV1.EvidenceRef> values = new ArrayList<>();
        values.add(RunCoachingOutputV1.EvidenceRef.CURRENT_DISTANCE_OUTCOME);
        values.add(RunCoachingOutputV1.EvidenceRef.TERMINAL_REFLECTION);
        if (input.anchor().state() == RunCoachingInputV1.Anchor.State.SELECTED) {
            values.add(RunCoachingOutputV1.EvidenceRef.PRIOR_DISTANCE_ANCHOR);
        }
        if (input.priorEvaluation().state()
                == RunCoachingInputV1.PriorEvaluation.State.EVALUATED) {
            values.add(RunCoachingOutputV1.EvidenceRef.PRIOR_MISSION_EVALUATION);
        }
        return List.copyOf(values);
    }

    private StringBuilder append(StringBuilder json, String key, Object value) {
        appendString(json, key).append(':');
        if (value == null) return json.append("null");
        if (value instanceof Number) return json.append(value);
        return appendString(json, value.toString());
    }

    private StringBuilder appendString(StringBuilder json, String value) {
        return json.append('"').append(value).append('"');
    }

    private String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }
}
