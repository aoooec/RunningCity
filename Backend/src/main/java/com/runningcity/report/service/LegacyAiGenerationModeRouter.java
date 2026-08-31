package com.runningcity.report.service;

import com.runningcity.report.dto.AiReportGenerationResponse;
import com.runningcity.run.dto.common.RunSessionPayload;

public final class LegacyAiGenerationModeRouter implements AiGenerationModeRouter {
    private final AiReportService legacyService;

    public LegacyAiGenerationModeRouter(AiReportService legacyService) {
        this.legacyService = legacyService;
    }

    @Override
    public void afterPhoneCompletion(
            long userId, long sessionId, RunSessionPayload payload
    ) {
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
        return AiReportGenerationResponse.legacy(
                legacyService.generateFromSession(userId, sessionId)
        );
    }
}
