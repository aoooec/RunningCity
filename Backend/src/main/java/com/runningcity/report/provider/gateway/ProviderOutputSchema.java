package com.runningcity.report.provider.gateway;

import com.runningcity.report.coaching.output.RunCoachingOutputV1;

import java.util.Objects;

public record ProviderOutputSchema(
        String name,
        RunCoachingOutputV1.ResultKind resultKind,
        String jsonSchema
) {
    public ProviderOutputSchema {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("provider schema name required");
        }
        Objects.requireNonNull(resultKind, "resultKind");
        if (jsonSchema == null || jsonSchema.isBlank()) {
            throw new IllegalArgumentException("provider schema content required");
        }
    }

    @Override
    public String toString() {
        return "ProviderOutputSchema[name=" + name + ", resultKind=" + resultKind + "]";
    }
}
