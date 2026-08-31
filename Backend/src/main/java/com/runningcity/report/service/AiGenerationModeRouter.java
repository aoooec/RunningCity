package com.runningcity.report.service;

import com.runningcity.report.dto.AiReportGenerationResponse;
import com.runningcity.run.dto.common.RunSessionPayload;

public interface AiGenerationModeRouter {
    void afterPhoneCompletion(long userId, long sessionId, RunSessionPayload payload);

    void afterWatchUpload(long userId, long sessionId, RunSessionPayload payload);

    AiReportGenerationResponse manual(long userId, long sessionId);
}
