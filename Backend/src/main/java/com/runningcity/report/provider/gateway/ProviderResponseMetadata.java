package com.runningcity.report.provider.gateway;

public record ProviderResponseMetadata(
        String model,
        String providerRequestId,
        Long inputTokens,
        Long outputTokens,
        Long totalTokens,
        long latencyMillis
) {
    public ProviderResponseMetadata {
        requireNonNegative(inputTokens, "inputTokens");
        requireNonNegative(outputTokens, "outputTokens");
        requireNonNegative(totalTokens, "totalTokens");
        if (latencyMillis < 0) {
            throw new IllegalArgumentException("latencyMillis must be non-negative");
        }
    }

    public static ProviderResponseMetadata unavailable(long latencyMillis) {
        return new ProviderResponseMetadata(null, null, null, null, null, latencyMillis);
    }

    @Override
    public String toString() {
        return "ProviderResponseMetadata[modelAvailable=" + (model != null)
                + ", requestIdAvailable=" + (providerRequestId != null)
                + ", usageAvailable=" + (totalTokens != null)
                + ", latencyMillis=" + latencyMillis + "]";
    }

    private static void requireNonNegative(Long value, String field) {
        if (value != null && value < 0) {
            throw new IllegalArgumentException(field + " must be non-negative");
        }
    }
}
