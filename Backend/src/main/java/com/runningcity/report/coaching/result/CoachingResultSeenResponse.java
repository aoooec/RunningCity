package com.runningcity.report.coaching.result;

import java.time.OffsetDateTime;

public record CoachingResultSeenResponse(
        long sessionId,
        boolean seen,
        OffsetDateTime seenAt
) {
}
