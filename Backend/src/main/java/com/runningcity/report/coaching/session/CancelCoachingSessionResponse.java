package com.runningcity.report.coaching.session;

import java.time.Instant;

public record CancelCoachingSessionResponse(
        long sessionId,
        String state,
        Instant cancelledAt,
        boolean noOp
) {
}
