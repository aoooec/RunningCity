package com.runningcity.report.provider.gateway;

import com.runningcity.report.coaching.output.ValidatedCoachingOutputV1;

import java.util.Objects;

public record ProviderCoachingResult(
        ValidatedCoachingOutputV1 output,
        ProviderResponseMetadata metadata
) {
    public ProviderCoachingResult {
        Objects.requireNonNull(output, "output");
        Objects.requireNonNull(metadata, "metadata");
    }

    @Override
    public String toString() {
        return "ProviderCoachingResult[resultKind=" + output.output().resultKind()
                + ", metadata=" + metadata + "]";
    }
}
