package com.runningcity.report.provider.gateway;

/** Allowlisted one-shot evidence. Provider request/response bodies never enter this value. */
public record ProviderOneShotReceipt(
        Outcome outcome,
        String requestSchemaVersion,
        String promptVersion,
        String responseModel,
        Long inputTokens,
        Long outputTokens,
        Long totalTokens,
        Long latencyMillis,
        int providerCallCount,
        String stableErrorCode
) {
    public ProviderOneShotReceipt {
        if (outcome == null || requestSchemaVersion == null
                || requestSchemaVersion.isBlank() || promptVersion == null
                || promptVersion.isBlank() || providerCallCount != 1) {
            throw new IllegalArgumentException("invalid one-shot receipt");
        }
        if ((outcome == Outcome.PASS) == (stableErrorCode != null)) {
            throw new IllegalArgumentException("one-shot receipt outcome mismatch");
        }
        if (stableErrorCode != null && stableErrorCode.isBlank()) {
            throw new IllegalArgumentException("one-shot receipt error code is blank");
        }
    }

    public static ProviderOneShotReceipt success(
            String requestSchemaVersion,
            String promptVersion,
            ProviderResponseMetadata metadata,
            int providerCallCount
    ) {
        return new ProviderOneShotReceipt(
                Outcome.PASS, requestSchemaVersion, promptVersion,
                metadata.model(), metadata.inputTokens(), metadata.outputTokens(),
                metadata.totalTokens(), metadata.latencyMillis(), providerCallCount, null
        );
    }

    public static ProviderOneShotReceipt failure(
            String requestSchemaVersion,
            String promptVersion,
            int providerCallCount,
            String stableErrorCode
    ) {
        return new ProviderOneShotReceipt(
                Outcome.FAIL, requestSchemaVersion, promptVersion,
                null, null, null, null, null, providerCallCount, stableErrorCode
        );
    }

    public enum Outcome {
        PASS,
        FAIL
    }
}
