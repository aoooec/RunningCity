package com.runningcity.report.coaching.output;

import com.runningcity.report.coaching.envelope.DistanceEnvelopeResult;
import com.runningcity.report.coaching.input.RunCoachingInputV1;

import java.util.EnumSet;
import java.util.List;
import java.util.Objects;

import static com.runningcity.report.coaching.output.CoachingOutputValidationException.ErrorCode;

public final class CoachingOutputDomainValidator {
    private static final int REPORT_TEXT_MAX_CODE_POINTS = 400;
    private static final int PROPOSAL_REASON_MAX_CODE_POINTS = 160;

    public ValidatedCoachingOutputV1 validate(
            RunCoachingInputV1 input,
            RunCoachingOutputV1 candidate
    ) {
        Objects.requireNonNull(input, "input");
        Objects.requireNonNull(candidate, "candidate");
        DistanceEnvelopeResult envelope = input.envelope();
        RunCoachingOutputV1.Report report = new RunCoachingOutputV1.Report(
                normalizeText(candidate.report().text(), REPORT_TEXT_MAX_CODE_POINTS),
                validateEvidence(candidate.report().evidenceRefs(), input)
        );

        if (envelope.decisionKind() == DistanceEnvelopeResult.DecisionKind.REPORT_ONLY) {
            if (candidate.resultKind() != RunCoachingOutputV1.ResultKind.REPORT_ONLY
                    || candidate.proposal() != null || envelope.noProposalReason() == null) {
                throw failure(ErrorCode.VALIDATION_OUTPUT_BRANCH);
            }
            return new ValidatedCoachingOutputV1(
                    new RunCoachingOutputV1(
                            RunCoachingOutputV1.OUTPUT_KIND,
                            RunCoachingOutputV1.SCHEMA_VERSION,
                            RunCoachingOutputV1.ResultKind.REPORT_ONLY,
                            report,
                            null
                    ),
                    envelope.noProposalReason()
            );
        }

        if (candidate.resultKind() != RunCoachingOutputV1.ResultKind.PROPOSAL
                || candidate.proposal() == null
                || envelope.inclusiveLowerBoundMetres() == null
                || envelope.inclusiveUpperBoundMetres() == null
                || envelope.noProposalReason() != null) {
            throw failure(ErrorCode.VALIDATION_OUTPUT_BRANCH);
        }
        RunCoachingOutputV1.Proposal proposal = validateProposal(
                candidate.proposal(), input, envelope
        );
        return new ValidatedCoachingOutputV1(
                new RunCoachingOutputV1(
                        RunCoachingOutputV1.OUTPUT_KIND,
                        RunCoachingOutputV1.SCHEMA_VERSION,
                        RunCoachingOutputV1.ResultKind.PROPOSAL,
                        report,
                        proposal
                ),
                null
        );
    }

    private RunCoachingOutputV1.Proposal validateProposal(
            RunCoachingOutputV1.Proposal proposal,
            RunCoachingInputV1 input,
            DistanceEnvelopeResult envelope
    ) {
        if (!"DISTANCE".equals(proposal.metric())
                || !"GTE".equals(proposal.operator())
                || !"METRES".equals(proposal.unit())) {
            throw failure(ErrorCode.VALIDATION_OUTPUT_PROPOSAL_CONSTRAINT);
        }
        long target = proposal.targetMetres();
        long lower = envelope.inclusiveLowerBoundMetres();
        long upper = envelope.inclusiveUpperBoundMetres();
        if (target < lower || target > upper) {
            throw failure(ErrorCode.VALIDATION_OUTPUT_TARGET_RANGE);
        }
        if (target % DistanceEnvelopeResult.TARGET_GRID_METRES != 0L) {
            throw failure(ErrorCode.VALIDATION_OUTPUT_TARGET_GRID);
        }
        return new RunCoachingOutputV1.Proposal(
                proposal.metric(), proposal.operator(), proposal.unit(), target,
                normalizeText(proposal.reason(), PROPOSAL_REASON_MAX_CODE_POINTS),
                validateEvidence(proposal.evidenceRefs(), input)
        );
    }

    private List<RunCoachingOutputV1.EvidenceRef> validateEvidence(
            List<RunCoachingOutputV1.EvidenceRef> evidence,
            RunCoachingInputV1 input
    ) {
        if (evidence == null || evidence.size() < 1 || evidence.size() > 3) {
            throw failure(ErrorCode.VALIDATION_OUTPUT_EVIDENCE);
        }
        EnumSet<RunCoachingOutputV1.EvidenceRef> unique = EnumSet.noneOf(
                RunCoachingOutputV1.EvidenceRef.class
        );
        for (RunCoachingOutputV1.EvidenceRef reference : evidence) {
            if (reference == null || !unique.add(reference)) {
                throw failure(ErrorCode.VALIDATION_OUTPUT_EVIDENCE);
            }
            if (reference == RunCoachingOutputV1.EvidenceRef.PRIOR_DISTANCE_ANCHOR
                    && input.anchor().state() != RunCoachingInputV1.Anchor.State.SELECTED) {
                throw failure(ErrorCode.VALIDATION_OUTPUT_EVIDENCE);
            }
            if (reference == RunCoachingOutputV1.EvidenceRef.PRIOR_MISSION_EVALUATION
                    && input.priorEvaluation().state()
                    != RunCoachingInputV1.PriorEvaluation.State.EVALUATED) {
                throw failure(ErrorCode.VALIDATION_OUTPUT_EVIDENCE);
            }
        }
        return List.copyOf(evidence);
    }

    private String normalizeText(String value, int maximumCodePoints) {
        if (value == null) {
            throw failure(ErrorCode.VALIDATION_OUTPUT_TEXT);
        }
        String trimmed = value.strip();
        if (trimmed.isEmpty() || trimmed.codePointCount(0, trimmed.length()) > maximumCodePoints
                || trimmed.codePoints().anyMatch(Character::isISOControl)) {
            throw failure(ErrorCode.VALIDATION_OUTPUT_TEXT);
        }
        return trimmed;
    }

    private CoachingOutputValidationException failure(ErrorCode code) {
        return new CoachingOutputValidationException(code);
    }
}
