package com.runningcity.report.coaching.decision;

import jakarta.validation.constraints.NotNull;

public record CoachingProposalDecisionRequest(
        @NotNull CoachingProposalDecisionType type,
        Long expectedActiveMissionId,
        @NotNull ProfileSync profileSync
) {
    public enum ProfileSync {
        NONE
    }
}
