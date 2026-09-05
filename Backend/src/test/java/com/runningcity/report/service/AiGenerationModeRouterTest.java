package com.runningcity.report.service;

import com.runningcity.global.exception.BaseException;
import com.runningcity.report.coaching.activation.CoachingSessionLaneRepository.GenerationLane;
import com.runningcity.report.coaching.activation.CoachingSessionLaneService;
import com.runningcity.report.dto.AiReportGenerationResponse;
import com.runningcity.report.job.service.AiJobQueryService;
import com.runningcity.run.dto.FinishRequest;
import com.runningcity.run.dto.WatchUploadRequest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AiGenerationModeRouterTest {
    @Test
    void legacyModeUsesOnlyLegacyGeneration() {
        AiReportService legacy = mock(AiReportService.class);
        AiGenerationModeRouter router = new LegacyAiGenerationModeRouter(legacy);
        FinishRequest payload = mock(FinishRequest.class);
        WatchUploadRequest watch = mock(WatchUploadRequest.class);
        when(legacy.generateFromSession(7L, 11L)).thenReturn("legacy-result");

        router.afterPhoneCompletion(7L, 11L, payload);
        router.afterWatchUpload(7L, 12L, watch);
        AiReportGenerationResponse manual = router.manual(7L, 11L);

        verify(legacy).generateAndSaveAsync(7L, 11L, payload);
        verify(legacy).generateAndSaveAsync(7L, 12L, watch);
        verify(legacy).generateFromSession(7L, 11L);
        assertEquals("LEGACY", manual.mode());
        assertEquals("SUCCEEDED", manual.state());
    }

    @Test
    void recoveryModeRoutesOnlyManualAndLeavesPhoneAndWatchToTheirContracts() {
        AiJobQueryService query = mock(AiJobQueryService.class);
        AiGenerationModeRouter router = new RecoveryAiGenerationModeRouter(query);
        FinishRequest payload = mock(FinishRequest.class);
        WatchUploadRequest watch = mock(WatchUploadRequest.class);
        AiReportGenerationResponse pending = new AiReportGenerationResponse(
                "RECOVERY_CONTRACT", "PENDING", "WAIT", null, null
        );
        when(query.request(7L, 11L)).thenReturn(pending);

        router.afterPhoneCompletion(7L, 11L, payload);
        router.afterWatchUpload(7L, 12L, watch);
        assertEquals(pending, router.manual(7L, 11L));

        verify(query).request(7L, 11L);
        verify(query, never()).request(7L, 12L);
    }

    @Test
    void selectedCoachingSessionNeverInvokesLegacyGeneration() {
        AiReportService legacy = mock(AiReportService.class);
        CoachingSessionLaneService lanes = mock(CoachingSessionLaneService.class);
        AiGenerationModeRouter router = new LegacyAiGenerationModeRouter(legacy, lanes);
        FinishRequest payload = mock(FinishRequest.class);
        when(lanes.requireOwnedFinalized(7L, 11L))
                .thenReturn(GenerationLane.COACHING_V1);

        router.afterPhoneCompletion(7L, 11L, payload);

        verify(legacy, never()).generateAndSaveAsync(7L, 11L, payload);
    }

    @Test
    void selectedCoachingSessionRejectsManualLegacyGeneration() {
        AiReportService legacy = mock(AiReportService.class);
        CoachingSessionLaneService lanes = mock(CoachingSessionLaneService.class);
        AiGenerationModeRouter router = new LegacyAiGenerationModeRouter(legacy, lanes);
        when(lanes.requireOwnedFinalized(7L, 11L))
                .thenReturn(GenerationLane.COACHING_V1);
        org.mockito.Mockito.doThrow(BaseException.class)
                .when(lanes).rejectLegacyGenerationForCoaching(GenerationLane.COACHING_V1);

        assertThrows(BaseException.class, () -> router.manual(7L, 11L));
        verify(legacy, never()).generateFromSession(7L, 11L);
    }
}
