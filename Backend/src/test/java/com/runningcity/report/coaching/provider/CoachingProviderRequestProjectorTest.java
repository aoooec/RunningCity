package com.runningcity.report.coaching.provider;

import com.runningcity.report.coaching.envelope.DistanceEnvelopeResult;
import com.runningcity.report.coaching.evidence.CoachingEvidenceAvailability;
import com.runningcity.report.coaching.input.RunCoachingInputV1;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoachingProviderRequestProjectorTest {
    private final CoachingProviderRequestProjector projector = new CoachingProviderRequestProjector();

    @Test
    void projectionIsDeterministicAndContainsOnlyTheApprovedProposalFacts() {
        CoachingProviderRequestV1 first = projector.project(input(true));
        CoachingProviderRequestV1 second = projector.project(input(true));
        String request = new String(first.utf8(), StandardCharsets.UTF_8);

        assertEquals(first.sha256(), second.sha256());
        assertEquals(request, new String(second.utf8(), StandardCharsets.UTF_8));
        assertTrue(request.contains("\"language\":\"ko-KR\""));
        assertTrue(request.contains("\"branch\":\"PROPOSAL\""));
        assertTrue(request.contains("\"metres\":5000"));
        assertTrue(request.contains("\"prior_anchor_metres\":4800"));
        assertTrue(request.contains("\"PRIOR_DISTANCE_ANCHOR\""));
        assertEquals("RUN_COACHING_PROMPT_V1", first.promptVersion());
        assertFalse(request.contains("include at least 1 and at most 3 values"));
        assertForbiddenAbsent(request);
    }

    @Test
    void reportOnlyProjectionOmitsUnavailableDistanceAndSubmittedOnlyValues() {
        String request = new String(projector.project(input(false)).utf8(), StandardCharsets.UTF_8);

        assertTrue(request.contains("\"branch\":\"REPORT_ONLY\""));
        assertTrue(request.contains("\"status\":\"MISSING\""));
        assertFalse(request.contains("\"metres\""));
        assertFalse(request.contains("perceived_effort"));
        assertTrue(request.contains("\"prior_anchor_metres\":null"));
        assertForbiddenAbsent(request);
    }

    @Test
    void schemaTwoProjectsPriorEvaluationWithoutInternalIdentity() {
        RunCoachingInputV1 legacy = input(true);
        RunCoachingInputV1 schemaTwo = new RunCoachingInputV1(
                RunCoachingInputV1.SCHEMA_VERSION,
                legacy.ownerUserId(), legacy.sourceSessionId(), legacy.sourceSetId(),
                legacy.runStartedAt(), legacy.sourceFinishSchemaVersion(),
                legacy.sourceFinishSha256(), legacy.distanceSnapshotId(),
                legacy.distanceSnapshotContractVersion(), legacy.distanceStatus(),
                legacy.distanceReason(), legacy.distanceMetres(),
                legacy.readinessContractVersion(), legacy.reflection(), legacy.anchor(),
                legacy.envelope(), new RunCoachingInputV1.PriorEvaluation(
                    RunCoachingInputV1.PriorEvaluation.State.EVALUATED,
                    401L, 501L, "RCV2-MISSION-EVALUATOR-001",
                    "RCV2-COACHING-CRITERIA-001", "c".repeat(64),
                    "DISTANCE", "GTE", "METRES", 5_000L,
                    "MET", "TARGET_REACHED", true
                )
        );

        CoachingProviderRequestV1 projected = projector.project(schemaTwo);
        String request = new String(projected.utf8(), StandardCharsets.UTF_8);
        assertEquals("2", projected.schemaVersion());
        assertEquals("RUN_COACHING_PROMPT_V5", projected.promptVersion());
        assertTrue(request.contains("\"prior_evaluation\":{"));
        assertTrue(request.contains("\"outcome\":\"MET\""));
        assertTrue(request.contains("\"target_metres\":5000"));
        assertTrue(request.contains("PRIOR_MISSION_EVALUATION"));
        assertTrue(request.contains("including report.evidence_refs and proposal.evidence_refs"));
        assertTrue(request.contains("select only values actually present in available_evidence_refs"));
        assertTrue(request.contains("include at least 1 value"));
        assertFalse(request.contains("at most 3"));
        assertTrue(request.contains("do not repeat a value within that array"));
        assertTrue(request.contains("do not include a value merely because it is available"));
        assertTrue(request.contains("All available values may be used"));
        assertTrue(request.contains("global schema enum"));
        assertTrue(request.contains("Validate report.evidence_refs and proposal.evidence_refs independently"));
        assertTrue(request.contains("natural Korean addressed directly to a runner"));
        assertTrue(request.contains("next target is an AI suggestion based on this run"));
        assertTrue(request.contains("If no prior record is supplied, refer only to this run"));
        assertTrue(request.contains("Never expose bounds, grid, validation, implementation, or testing mechanics"));
        assertTrue(request.contains("서버, 허용 범위, 허용범위, 하한, 검증용, 결정론적, 스키마"));
        assertNotEquals(projector.project(legacy).sha256(), projected.sha256());
        assertForbiddenAbsent(request);
    }

    @Test
    void schemaTwoPromptProjectsOnlyTheDynamicEvidenceAllowlist() {
        RunCoachingInputV1 legacy = input(false);
        RunCoachingInputV1 schemaTwo = new RunCoachingInputV1(
                RunCoachingInputV1.SCHEMA_VERSION,
                legacy.ownerUserId(), legacy.sourceSessionId(), legacy.sourceSetId(),
                legacy.runStartedAt(), legacy.sourceFinishSchemaVersion(),
                legacy.sourceFinishSha256(), legacy.distanceSnapshotId(),
                legacy.distanceSnapshotContractVersion(), legacy.distanceStatus(),
                legacy.distanceReason(), legacy.distanceMetres(),
                legacy.readinessContractVersion(), legacy.reflection(), legacy.anchor(),
                legacy.envelope(), RunCoachingInputV1.PriorEvaluation.notApplicable()
        );

        CoachingProviderRequestV1 projected = projector.project(schemaTwo);
        String request = new String(projected.utf8(), StandardCharsets.UTF_8);

        assertEquals("RUN_COACHING_PROMPT_V5", projected.promptVersion());
        assertTrue(request.contains("\"available_evidence_refs\":[\"CURRENT_DISTANCE_OUTCOME\",\"TERMINAL_REFLECTION\"]"));
        assertFalse(request.contains("PRIOR_DISTANCE_ANCHOR"));
        assertFalse(request.contains("PRIOR_MISSION_EVALUATION"));
        assertForbiddenAbsent(request);
    }

    @Test
    void projectionAndDomainShareTheExactDeterministicAvailabilityPolicy() {
        for (RunCoachingInputV1 input : List.of(
                currentInput(false, false, false),
                currentInput(true, true, false),
                currentInput(true, true, true)
        )) {
            String request = new String(projector.project(input).utf8(), StandardCharsets.UTF_8);
            String expected = CoachingEvidenceAvailability.availableFor(input).stream()
                    .map(reference -> "\"" + reference.name() + "\"")
                    .collect(java.util.stream.Collectors.joining(","));
            assertTrue(request.contains("\"available_evidence_refs\":[" + expected + "]"));
            assertTrue(CoachingEvidenceAvailability.isValidSelection(
                    CoachingEvidenceAvailability.availableFor(input),
                    CoachingEvidenceAvailability.availableFor(input)
            ));
        }
    }

    @Test
    void providerRequestAuditAcceptsEveryHistoricalAndCurrentPromptPair() {
        byte[] bytes = "x".getBytes(StandardCharsets.UTF_8);
        String digest = "a".repeat(64);
        for (String[] pair : List.of(
                new String[]{"1", "RUN_COACHING_PROMPT_V1"},
                new String[]{"2", "RUN_COACHING_PROMPT_V2"},
                new String[]{"2", "RUN_COACHING_PROMPT_V3"},
                new String[]{"2", "RUN_COACHING_PROMPT_V4"},
                new String[]{"2", "RUN_COACHING_PROMPT_V5"}
        )) {
            assertEquals(pair[1], new CoachingProviderRequestV1(
                    pair[1], pair[0], bytes, digest
            ).promptVersion());
        }
    }

    private void assertForbiddenAbsent(String request) {
        for (String forbidden : new String[]{"owner", "user", "session", "source_set", "snapshot", "mission_id",
                "attempt", "timestamp", "sha", "hash", "gps", "route", "heart_rate", "cadence",
                "duration", "pace", "steps", "calories", "elevation", "note", "credential"}) {
            assertFalse(request.contains(forbidden), forbidden);
        }
    }

    private RunCoachingInputV1 input(boolean proposal) {
        DistanceEnvelopeResult envelope = proposal
                ? DistanceEnvelopeResult.envelope(DistanceEnvelopeResult.Direction.INCREASE_ALLOWED, 5000, 5500)
                : DistanceEnvelopeResult.reportOnly(DistanceEnvelopeResult.NoProposalReason.DISTANCE_MISSING);
        return new RunCoachingInputV1(
                91L, 101L, 301L, Instant.ofEpochSecond(1_700_000_000L), (short) 1,
                "a".repeat(64), 201L, "RCV2-DISTANCE-SNAPSHOT-001",
                proposal ? RunCoachingInputV1.DistanceStatus.AVAILABLE : RunCoachingInputV1.DistanceStatus.MISSING,
                proposal ? "NONE" : "SOURCE_MISSING", proposal ? 5000L : null,
                "RCV2-COACHING-READINESS-001",
                proposal ? new RunCoachingInputV1.Reflection("SUBMITTED", Instant.ofEpochSecond(1_700_000_100L), 1,
                        Instant.ofEpochSecond(1_700_000_100L), 3, 2)
                        : new RunCoachingInputV1.Reflection("TIMED_OUT", Instant.ofEpochSecond(1_700_000_100L), null, null, null, null),
                proposal ? new RunCoachingInputV1.Anchor(RunCoachingInputV1.Anchor.State.SELECTED, 88L,
                        Instant.ofEpochSecond(1_699_000_000L), (short) 1, "b".repeat(64), 191L,
                        "RCV2-DISTANCE-SNAPSHOT-001", 4800L) : RunCoachingInputV1.Anchor.notApplicable(),
                envelope
        );
    }

    private RunCoachingInputV1 currentInput(
            boolean proposal,
            boolean anchorAvailable,
            boolean priorEvaluationAvailable
    ) {
        RunCoachingInputV1 legacy = input(proposal);
        RunCoachingInputV1.Anchor anchor = anchorAvailable
                ? legacy.anchor() : RunCoachingInputV1.Anchor.notApplicable();
        RunCoachingInputV1.PriorEvaluation prior = priorEvaluationAvailable
                ? new RunCoachingInputV1.PriorEvaluation(
                        RunCoachingInputV1.PriorEvaluation.State.EVALUATED,
                        401L, 501L, "RCV2-MISSION-EVALUATOR-001",
                        "RCV2-COACHING-CRITERIA-001", "c".repeat(64),
                        "DISTANCE", "GTE", "METRES", 5_000L,
                        "MET", "TARGET_REACHED", true
                ) : RunCoachingInputV1.PriorEvaluation.notApplicable();
        return new RunCoachingInputV1(
                RunCoachingInputV1.SCHEMA_VERSION,
                legacy.ownerUserId(), legacy.sourceSessionId(), legacy.sourceSetId(),
                legacy.runStartedAt(), legacy.sourceFinishSchemaVersion(),
                legacy.sourceFinishSha256(), legacy.distanceSnapshotId(),
                legacy.distanceSnapshotContractVersion(), legacy.distanceStatus(),
                legacy.distanceReason(), legacy.distanceMetres(),
                legacy.readinessContractVersion(), legacy.reflection(), anchor,
                legacy.envelope(), prior
        );
    }
}
