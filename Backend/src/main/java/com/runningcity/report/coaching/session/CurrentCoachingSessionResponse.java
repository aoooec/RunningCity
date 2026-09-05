package com.runningcity.report.coaching.session;

import java.time.Instant;

public record CurrentCoachingSessionResponse(Session session) {
    public record Session(long sessionId, Instant openedAt) {
    }
}
