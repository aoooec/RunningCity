package com.runningcity.report.job.port;

public record AiModelResult(String model, String content) {
    public AiModelResult {
        if (model == null || model.isBlank()) {
            throw new IllegalArgumentException("model is required");
        }
    }
}
