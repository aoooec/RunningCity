package com.runningcity.report.job.port;

public record AiModelRequest(
        String inputKind,
        int schemaVersion,
        String canonicalSha256,
        String canonicalPayload,
        int attemptNo
) {
    public AiModelRequest {
        if (!"V1_REPORT_COMPAT".equals(inputKind) && !"RUN_COACHING_V1".equals(inputKind)) {
            throw new IllegalArgumentException("unsupported input kind");
        }
        if (schemaVersion != 1 || canonicalSha256 == null
                || !canonicalSha256.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("invalid immutable input trace");
        }
        if (canonicalPayload == null || attemptNo < 1) {
            throw new IllegalArgumentException("payload and attempt are required");
        }
    }
}
