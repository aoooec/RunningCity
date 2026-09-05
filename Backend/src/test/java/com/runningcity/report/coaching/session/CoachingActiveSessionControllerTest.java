package com.runningcity.report.coaching.session;

import com.runningcity.auth.security.CurrentUser;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CoachingActiveSessionControllerTest {
    @Test
    void currentAndCancelUseOnlyAuthenticatedOwner() {
        CoachingActiveSessionService service = mock(CoachingActiveSessionService.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        when(currentUser.requireUserId()).thenReturn(7L);
        Instant openedAt = Instant.parse("2026-09-05T00:00:00Z");
        Instant cancelledAt = Instant.parse("2026-09-05T00:01:00Z");
        when(service.current(7L)).thenReturn(new CurrentCoachingSessionResponse(
                new CurrentCoachingSessionResponse.Session(11L, openedAt)
        ));
        when(service.cancel(7L, 11L)).thenReturn(
                new CancelCoachingSessionResponse(11L, "CANCELLED", cancelledAt, false)
        );
        CoachingActiveSessionController controller =
                new CoachingActiveSessionController(service, currentUser);

        assertEquals(11L, controller.current().getBody().getData().session().sessionId());
        assertEquals("CANCELLED", controller.cancel(11L).getBody().getData().state());
        verify(service).current(7L);
        verify(service).cancel(7L, 11L);
    }
}
