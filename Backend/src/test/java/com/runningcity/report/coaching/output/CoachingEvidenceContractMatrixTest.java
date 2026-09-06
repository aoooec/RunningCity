package com.runningcity.report.coaching.output;

import com.runningcity.report.coaching.envelope.DistanceEnvelopeResult;
import com.runningcity.report.coaching.evidence.CoachingEvidenceAvailability;
import com.runningcity.report.coaching.input.RunCoachingInputV1;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static com.runningcity.report.coaching.output.CoachingOutputValidationException.ErrorCode;
import static com.runningcity.report.coaching.output.RunCoachingOutputV1.EvidenceRef;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoachingEvidenceContractMatrixTest {
    private static final List<EvidenceRef> ALL_AVAILABLE = List.of(
            EvidenceRef.CURRENT_DISTANCE_OUTCOME,
            EvidenceRef.TERMINAL_REFLECTION,
            EvidenceRef.PRIOR_DISTANCE_ANCHOR,
            EvidenceRef.PRIOR_MISSION_EVALUATION
    );
    private static final List<EvidenceRef> VALID = List.of(
            EvidenceRef.CURRENT_DISTANCE_OUTCOME
    );
    private final CoachingOutputDomainValidator validator = new CoachingOutputDomainValidator();

    @Test
    void oneThroughFourDistinctAvailableRefsPassForBothBranchesAndFields() {
        for (int count = 1; count <= 4; count++) {
            List<EvidenceRef> evidence = ALL_AVAILABLE.subList(0, count);
            validator.validate(allAvailable(reportOnlyEnvelope()), reportOnly(evidence));
            validator.validate(allAvailable(proposalEnvelope()), proposal(evidence, evidence));
        }
    }

    @Test
    void allFourAvailableRefsPassForReportOnlyAndBothProposalFields() {
        validator.validate(allAvailable(reportOnlyEnvelope()), reportOnly(ALL_AVAILABLE));
        validator.validate(
                allAvailable(proposalEnvelope()), proposal(ALL_AVAILABLE, ALL_AVAILABLE)
        );
    }

    @Test
    void zeroAndDuplicateRefsFailAsOutputEvidenceForEachField() {
        List<List<EvidenceRef>> invalid = List.of(
                List.of(),
                List.of(EvidenceRef.CURRENT_DISTANCE_OUTCOME,
                        EvidenceRef.CURRENT_DISTANCE_OUTCOME)
        );
        for (List<EvidenceRef> evidence : invalid) {
            assertEvidenceFailure(allAvailable(reportOnlyEnvelope()), reportOnly(evidence));
            assertEvidenceFailure(allAvailable(proposalEnvelope()), proposal(evidence, VALID));
            assertEvidenceFailure(allAvailable(proposalEnvelope()), proposal(VALID, evidence));
        }
    }

    @Test
    void everyNonemptyUniqueSubsetPassesForAvailabilitySizesOneThroughFour() {
        for (int availableCount = 1; availableCount <= ALL_AVAILABLE.size(); availableCount++) {
            List<EvidenceRef> available = ALL_AVAILABLE.subList(0, availableCount);
            for (int mask = 1; mask < (1 << availableCount); mask++) {
                List<EvidenceRef> selection = new java.util.ArrayList<>();
                for (int index = 0; index < availableCount; index++) {
                    if ((mask & (1 << index)) != 0) selection.add(available.get(index));
                }
                assertTrue(CoachingEvidenceAvailability.isValidSelection(selection, available));
            }
            assertFalse(CoachingEvidenceAvailability.isValidSelection(List.of(), available));
            assertFalse(CoachingEvidenceAvailability.isValidSelection(
                    List.of(available.get(0), available.get(0)), available
            ));
            if (availableCount < ALL_AVAILABLE.size()) {
                assertFalse(CoachingEvidenceAvailability.isValidSelection(
                        List.of(ALL_AVAILABLE.get(availableCount)), available
                ));
            }
        }
    }

    @Test
    void globallyKnownButUnavailablePriorRefsFailForEachBranchAndField() {
        for (EvidenceRef unavailable : List.of(
                EvidenceRef.PRIOR_DISTANCE_ANCHOR,
                EvidenceRef.PRIOR_MISSION_EVALUATION
        )) {
            List<EvidenceRef> evidence = List.of(unavailable);
            assertEvidenceFailure(noneAvailable(reportOnlyEnvelope()), reportOnly(evidence));
            assertEvidenceFailure(noneAvailable(proposalEnvelope()), proposal(evidence, VALID));
            assertEvidenceFailure(noneAvailable(proposalEnvelope()), proposal(VALID, evidence));
        }
    }

    private void assertEvidenceFailure(RunCoachingInputV1 input, RunCoachingOutputV1 output) {
        CoachingOutputValidationException failure = assertThrows(
                CoachingOutputValidationException.class,
                () -> validator.validate(input, output)
        );
        assertEquals(ErrorCode.VALIDATION_OUTPUT_EVIDENCE, failure.errorCode());
    }

    private RunCoachingOutputV1 reportOnly(List<EvidenceRef> reportEvidence) {
        return new RunCoachingOutputV1(
                RunCoachingOutputV1.OUTPUT_KIND, RunCoachingOutputV1.SCHEMA_VERSION,
                RunCoachingOutputV1.ResultKind.REPORT_ONLY,
                new RunCoachingOutputV1.Report("report", reportEvidence), null
        );
    }

    private RunCoachingOutputV1 proposal(
            List<EvidenceRef> reportEvidence,
            List<EvidenceRef> proposalEvidence
    ) {
        return new RunCoachingOutputV1(
                RunCoachingOutputV1.OUTPUT_KIND, RunCoachingOutputV1.SCHEMA_VERSION,
                RunCoachingOutputV1.ResultKind.PROPOSAL,
                new RunCoachingOutputV1.Report("report", reportEvidence),
                new RunCoachingOutputV1.Proposal(
                        "DISTANCE", "GTE", "METRES", 5_000L,
                        "reason", proposalEvidence
                )
        );
    }

    private RunCoachingInputV1 allAvailable(DistanceEnvelopeResult envelope) {
        return input(envelope, true, true);
    }

    private RunCoachingInputV1 noneAvailable(DistanceEnvelopeResult envelope) {
        return input(envelope, false, false);
    }

    private RunCoachingInputV1 input(
            DistanceEnvelopeResult envelope,
            boolean anchorAvailable,
            boolean priorEvaluationAvailable
    ) {
        boolean reportOnly = envelope.decisionKind()
                == DistanceEnvelopeResult.DecisionKind.REPORT_ONLY;
        RunCoachingInputV1.Anchor anchor = anchorAvailable
                ? new RunCoachingInputV1.Anchor(
                        RunCoachingInputV1.Anchor.State.SELECTED, 9L,
                        Instant.parse("2026-09-01T00:00:00Z"), (short) 1,
                        "b".repeat(64), 19L, "RCV2-DISTANCE-SNAPSHOT-001", 4_800L
                ) : RunCoachingInputV1.Anchor.notApplicable();
        RunCoachingInputV1.PriorEvaluation prior = priorEvaluationAvailable
                ? new RunCoachingInputV1.PriorEvaluation(
                        RunCoachingInputV1.PriorEvaluation.State.EVALUATED,
                        29L, 39L, "RCV2-MISSION-EVALUATOR-001",
                        "RCV2-COACHING-CRITERIA-001", "c".repeat(64),
                        "DISTANCE", "GTE", "METRES", 5_000L,
                        "MET", "TARGET_REACHED", true
                ) : RunCoachingInputV1.PriorEvaluation.notApplicable();
        return new RunCoachingInputV1(
                RunCoachingInputV1.SCHEMA_VERSION,
                1L, 2L, 3L, Instant.parse("2026-09-05T00:00:00Z"), (short) 1,
                "a".repeat(64), 4L, "RCV2-DISTANCE-SNAPSHOT-001",
                reportOnly ? RunCoachingInputV1.DistanceStatus.MISSING
                        : RunCoachingInputV1.DistanceStatus.AVAILABLE,
                reportOnly ? "SOURCE_MISSING" : "NONE", reportOnly ? null : 5_000L,
                "RCV2-COACHING-READINESS-001",
                new RunCoachingInputV1.Reflection(
                        "SKIPPED_BY_USER", Instant.parse("2026-09-05T01:00:00Z"),
                        null, null, null, null
                ), anchor, envelope, prior
        );
    }

    private DistanceEnvelopeResult proposalEnvelope() {
        return DistanceEnvelopeResult.envelope(
                DistanceEnvelopeResult.Direction.INCREASE_ALLOWED, 5_000L, 5_500L
        );
    }

    private DistanceEnvelopeResult reportOnlyEnvelope() {
        return DistanceEnvelopeResult.reportOnly(
                DistanceEnvelopeResult.NoProposalReason.DISTANCE_MISSING
        );
    }
}
