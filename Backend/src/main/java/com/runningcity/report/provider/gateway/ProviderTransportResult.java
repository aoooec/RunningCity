package com.runningcity.report.provider.gateway;

import java.util.Objects;

public record ProviderTransportResult(
        byte[] outputUtf8,
        ProviderResponseMetadata metadata
) {
    public ProviderTransportResult {
        outputUtf8 = Objects.requireNonNull(outputUtf8, "outputUtf8").clone();
        Objects.requireNonNull(metadata, "metadata");
    }

    @Override
    public byte[] outputUtf8() {
        return outputUtf8.clone();
    }

    @Override
    public String toString() {
        return "ProviderTransportResult[outputBytes=" + outputUtf8.length
                + ", metadata=" + metadata + "]";
    }
}
