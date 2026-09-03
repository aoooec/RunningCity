package com.runningcity.report.provider.gateway;

import java.util.Objects;

public record ProviderCallSpec(String prompt, ProviderOutputSchema outputSchema) {
    public ProviderCallSpec {
        if (prompt == null || prompt.isBlank()) {
            throw new IllegalArgumentException("provider prompt required");
        }
        Objects.requireNonNull(outputSchema, "outputSchema");
    }

    @Override
    public String toString() {
        return "ProviderCallSpec[schema=" + outputSchema.name() + "]";
    }
}
