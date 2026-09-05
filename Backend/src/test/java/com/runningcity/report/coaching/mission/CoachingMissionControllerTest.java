package com.runningcity.report.coaching.mission;

import com.runningcity.auth.security.CurrentUser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CoachingMissionControllerTest {
    @Test
    void activeMissionUsesOnlyAuthenticatedOwner() {
        CoachingMissionService service = mock(CoachingMissionService.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        when(currentUser.requireUserId()).thenReturn(7L);
        CoachingMissionStateResponse expected = new CoachingMissionStateResponse(null);
        when(service.getActive(7L)).thenReturn(expected);

        var response = new CoachingMissionController(service, currentUser).getActive();

        assertEquals(expected, response.getBody().getData());
        verify(service).getActive(7L);
    }
}
