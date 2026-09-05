package com.runningcity.report.coaching.result;

import com.runningcity.auth.security.CurrentUser;
import com.runningcity.report.coaching.decision.ReportOnlyMaintainController;
import com.runningcity.report.coaching.decision.ReportOnlyMaintainResponse;
import com.runningcity.report.coaching.decision.ReportOnlyMaintainService;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CoachingResultControllerTest {
    @Test
    void readsUseOnlyAuthenticatedOwner() {
        CoachingResultService service = mock(CoachingResultService.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        when(currentUser.requireUserId()).thenReturn(7L);
        when(service.unseen(7L)).thenReturn(List.of());

        var response = new CoachingResultController(service, currentUser).unseen();

        assertEquals(List.of(), response.getBody().getData());
        verify(service).unseen(7L);
    }

    @Test
    void seenMutationUsesOnlyAuthenticatedOwner() {
        CoachingResultSeenService service = mock(CoachingResultSeenService.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        when(currentUser.requireUserId()).thenReturn(7L);
        var expected = new CoachingResultSeenResponse(
                11L, true, java.time.OffsetDateTime.parse("2026-09-05T00:00:00Z")
        );
        when(service.markSeen(7L, 11L)).thenReturn(expected);

        var response = new CoachingResultSeenController(service, currentUser).markSeen(11L);

        assertEquals(expected, response.getBody().getData());
        verify(service).markSeen(7L, 11L);
    }

    @Test
    void reportOnlyMaintainUsesOnlyAuthenticatedOwner() {
        ReportOnlyMaintainService service = mock(ReportOnlyMaintainService.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        when(currentUser.requireUserId()).thenReturn(7L);
        var expected = new ReportOnlyMaintainResponse(
                "MAINTAIN", 31L, "ACTIVE", false,
                java.time.OffsetDateTime.parse("2026-09-05T00:00:00Z")
        );
        when(service.maintain(7L, 11L)).thenReturn(expected);

        var response = new ReportOnlyMaintainController(service, currentUser).maintain(11L);

        assertEquals(expected, response.getBody().getData());
        verify(service).maintain(7L, 11L);
    }
}
