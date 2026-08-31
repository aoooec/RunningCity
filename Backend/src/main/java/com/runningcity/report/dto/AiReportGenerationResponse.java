package com.runningcity.report.dto;

public record AiReportGenerationResponse(
        String mode,
        String state,
        String nextAction,
        String errorCode,
        String content
) {
    public static AiReportGenerationResponse legacy(String content) {
        return content == null
                ? new AiReportGenerationResponse(
                        "LEGACY", "FAILED_FINAL", "NONE", "LEGACY_NO_RESULT", null
                )
                : new AiReportGenerationResponse(
                        "LEGACY", "SUCCEEDED", "NONE", null, content
                );
    }

    public static AiReportGenerationResponse notEligible() {
        return new AiReportGenerationResponse(
                "RECOVERY_CONTRACT", "NOT_ELIGIBLE", "NONE", "NOT_ELIGIBLE", null
        );
    }

    public static AiReportGenerationResponse recovered(String content) {
        return new AiReportGenerationResponse(
                "RECOVERY_CONTRACT", "SUCCEEDED", "NONE", null, content
        );
    }
}
