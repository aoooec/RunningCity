package com.runningcity.run.reflection.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record RunReflectionRequest(
        @NotNull @Min(1) @Max(5) Integer perceivedEffort,
        @NotNull @Min(1) @Max(3) Integer satisfaction,
        String note
) {
}
