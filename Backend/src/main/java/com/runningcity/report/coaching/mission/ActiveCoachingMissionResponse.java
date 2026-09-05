package com.runningcity.report.coaching.mission;

import java.time.OffsetDateTime;

public record ActiveCoachingMissionResponse(
        long missionId,
        String metric,
        String operator,
        String unit,
        long targetMetres,
        String status,
        OffsetDateTime activatedAt
) {
}
