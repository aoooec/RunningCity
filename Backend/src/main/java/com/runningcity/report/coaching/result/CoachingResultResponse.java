package com.runningcity.report.coaching.result;

import com.runningcity.report.coaching.decision.CoachingProposalDecisionType;

import java.time.OffsetDateTime;
import java.util.List;

public record CoachingResultResponse(
        long sessionId,
        String resultKind,
        Report report,
        Proposal proposal,
        String reportOnlyReason,
        Decision decision,
        MaintainAction maintainAction,
        boolean maintainAllowed,
        boolean rejectAllowed,
        Long expectedActiveMissionId,
        boolean seen,
        OffsetDateTime createdAt
) {
    public record Report(String text, List<String> evidenceRefs) {
        public Report {
            evidenceRefs = List.copyOf(evidenceRefs);
        }
    }

    public record Proposal(
            String metric,
            String operator,
            String unit,
            long targetMetres,
            String reason,
            List<String> evidenceRefs
    ) {
        public Proposal {
            evidenceRefs = List.copyOf(evidenceRefs);
        }
    }

    public record Decision(
            CoachingProposalDecisionType type,
            String proposalStatus,
            Long missionId,
            OffsetDateTime decidedAt
    ) {
    }

    public record MaintainAction(long missionId, OffsetDateTime maintainedAt) {
    }
}
