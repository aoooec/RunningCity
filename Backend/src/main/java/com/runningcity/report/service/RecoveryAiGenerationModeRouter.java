package com.runningcity.report.service;

import com.runningcity.report.dto.AiReportGenerationResponse;
import com.runningcity.report.job.service.AiJobQueryService;
import com.runningcity.run.dto.common.RunSessionPayload;

public final class RecoveryAiGenerationModeRouter implements AiGenerationModeRouter {
    private final AiJobQueryService queryService;

    public RecoveryAiGenerationModeRouter(AiJobQueryService queryService) {
        this.queryService = queryService;
    }

    @Override
    public void afterPhoneCompletion(
            long userId, long sessionId, RunSessionPayload payload
    ) {
        // RunService created the durable job in the run-completion transaction.
    }

    @Override
    public void afterWatchUpload(
            long userId, long sessionId, RunSessionPayload payload
    ) {
        // Contract scope is NORMAL + PHONE; watch AI generation is intentionally off.
    }

    @Override
    public AiReportGenerationResponse manual(long userId, long sessionId) {
        return queryService.request(userId, sessionId);
    }
}
