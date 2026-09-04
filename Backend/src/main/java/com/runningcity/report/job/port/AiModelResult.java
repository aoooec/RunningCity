package com.runningcity.report.job.port;

import com.runningcity.report.provider.gateway.ProviderCoachingResult;

public record AiModelResult(String model, String content, ProviderCoachingResult coachingResult) {
    public AiModelResult(String model, String content) {
        this(model, content, null);
    }

    public static AiModelResult coaching(String model, ProviderCoachingResult result) {
        return new AiModelResult(model, null, result);
    }

    public AiModelResult {
        if (model == null || model.isBlank()) {
            throw new IllegalArgumentException("model is required");
        }
        if ((content == null) == (coachingResult == null)) {
            throw new IllegalArgumentException("result must contain exactly one contract payload");
        }
    }
}
