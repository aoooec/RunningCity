package com.runningcity.run.reflection.dto;

import com.runningcity.run.reflection.domain.ReflectionState;

import java.time.Instant;

public record RunReflectionResponse(
        long sessionId,
        ReflectionState state,
        Instant waitStartedAt,
        Instant deadlineAt,
        Instant terminalAt,
        ReflectionVersionResponse latestVersion
) {
    public record ReflectionVersionResponse(
            int version,
            int perceivedEffort,
            int satisfaction,
            String note,
            Instant submittedAt,
            Instant updatedAt
    ) {
    }
}
