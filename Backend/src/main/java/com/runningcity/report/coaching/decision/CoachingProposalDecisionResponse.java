package com.runningcity.report.coaching.decision;

import java.time.OffsetDateTime;

public record CoachingProposalDecisionResponse(
        CoachingProposalDecisionType type,
        String proposalStatus,
        Long missionId,
        String missionStatus,
        boolean noOp,
        OffsetDateTime decidedAt
) {
}
