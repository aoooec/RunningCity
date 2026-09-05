package com.runningcity.report.service;

import com.runningcity.report.dto.AiReportGenerationResponse;
import com.runningcity.report.coaching.activation.CoachingSessionLaneService;
import com.runningcity.report.coaching.activation.CoachingSessionLaneRepository.GenerationLane;
import com.runningcity.run.dto.common.RunSessionPayload;

public final class LegacyAiGenerationModeRouter implements AiGenerationModeRouter {
    private final AiReportService legacyService;
    private final CoachingSessionLaneService laneService;

    public LegacyAiGenerationModeRouter(
            AiReportService legacyService,
            CoachingSessionLaneService laneService
    ) {
        this.legacyService = legacyService;
        this.laneService = laneService;
    }

    public LegacyAiGenerationModeRouter(AiReportService legacyService) {
        this(legacyService, null);
    }

    @Override
    public void afterPhoneCompletion(
            long userId, long sessionId, RunSessionPayload payload
    ) {
        if (laneService != null) {
            var lane = laneService.requireOwnedFinalized(userId, sessionId);
            if (lane == GenerationLane.COACHING_V1) {
                return;
            }
        }
        legacyService.generateAndSaveAsync(userId, sessionId, payload);
    }

    @Override
    public void afterWatchUpload(
            long userId, long sessionId, RunSessionPayload payload
    ) {
        legacyService.generateAndSaveAsync(userId, sessionId, payload);
    }

    @Override
    public AiReportGenerationResponse manual(long userId, long sessionId) {
        if (laneService != null) {
            var lane = laneService.requireOwnedFinalized(userId, sessionId);
            laneService.rejectLegacyGenerationForCoaching(lane);
        }
        return AiReportGenerationResponse.legacy(
                legacyService.generateFromSession(userId, sessionId)
        );
    }
}
