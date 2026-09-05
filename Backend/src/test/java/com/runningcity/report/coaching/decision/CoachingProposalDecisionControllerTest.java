package com.runningcity.report.coaching.decision;

import com.runningcity.auth.security.CurrentUser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CoachingProposalDecisionControllerTest {
    @Test
    void decisionUsesAuthenticatedOwnerAndCarriesNoClientTargetOrSource() {
        CoachingProposalDecisionService service = mock(CoachingProposalDecisionService.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        when(currentUser.requireUserId()).thenReturn(7L);
        var request = new CoachingProposalDecisionRequest(
                CoachingProposalDecisionType.ACCEPT,
                31L,
                CoachingProposalDecisionRequest.ProfileSync.NONE
        );
        var expected = new CoachingProposalDecisionResponse(
                CoachingProposalDecisionType.ACCEPT,
                "ACCEPTED",
                32L,
                "ACTIVE",
                false,
                java.time.OffsetDateTime.parse("2026-09-05T00:00:00Z")
        );
        when(service.decide(7L, 11L, request)).thenReturn(expected);

        var response = new CoachingProposalDecisionController(service, currentUser)
                .decide(11L, request);

        assertEquals(expected, response.getBody().getData());
        verify(service).decide(7L, 11L, request);
        assertEquals(
                java.util.Set.of("type", "expectedActiveMissionId", "profileSync"),
                java.util.Arrays.stream(CoachingProposalDecisionRequest.class.getRecordComponents())
                        .map(java.lang.reflect.RecordComponent::getName)
                        .collect(java.util.stream.Collectors.toSet())
        );
    }
}
