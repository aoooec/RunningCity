package com.runningcity.report.coaching.status;

import com.runningcity.auth.security.CurrentUser;
import com.runningcity.report.job.domain.AiJobState;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class CoachingStatusControllerTest {
    @Test
    void getUsesOnlyAuthenticatedOwnerAndReturnsPublicContract() {
        CoachingStatusService service = mock(CoachingStatusService.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        when(currentUser.requireUserId()).thenReturn(7L);
        CoachingStatusResponse expected = new CoachingStatusResponse(
                AiJobState.PROCESSING, false, null
        );
        when(service.get(7L, 11L)).thenReturn(expected);

        var response = new CoachingStatusController(service, currentUser).get(11L);

        assertEquals(expected, response.getBody().getData());
        verify(service).get(7L, 11L);
    }

    @Test
    void retryUsesAuthenticatedOwnerAndKeepsPublicResponseShape() {
        CoachingStatusService service = mock(CoachingStatusService.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        when(currentUser.requireUserId()).thenReturn(7L);
        CoachingStatusResponse expected = new CoachingStatusResponse(
                AiJobState.PENDING, false, null
        );
        when(service.retry(7L, 11L)).thenReturn(expected);

        var response = new CoachingStatusController(service, currentUser).retry(11L);

        assertEquals(expected, response.getBody().getData());
        assertFalse(response.getBody().getData().retryAllowed());
        verify(service).retry(7L, 11L);
    }

    @Test
    void responseTypeContainsOnlyPublicStatusAndRetryFields() {
        assertEquals(
                java.util.Set.of("status", "retryAllowed", "retryAvailableAt"),
                java.util.Arrays.stream(CoachingStatusResponse.class.getRecordComponents())
                        .map(java.lang.reflect.RecordComponent::getName)
                        .collect(java.util.stream.Collectors.toSet())
        );
        CoachingStatusResponse future = new CoachingStatusResponse(
                AiJobState.FAILED_RETRYABLE,
                false,
                OffsetDateTime.parse("2026-09-05T12:00:00Z")
        );
        assertEquals(AiJobState.FAILED_RETRYABLE, future.status());
    }
}
