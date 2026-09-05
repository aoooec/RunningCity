package com.runningcity.report.coaching.result;

import java.time.OffsetDateTime;

public record UnseenCoachingResultResponse(
        long sessionId,
        String resultKind,
        OffsetDateTime createdAt
) {
}
