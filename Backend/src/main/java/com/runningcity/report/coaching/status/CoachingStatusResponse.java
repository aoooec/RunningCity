package com.runningcity.report.coaching.status;

import com.runningcity.report.job.domain.AiJobState;

import java.time.OffsetDateTime;

public record CoachingStatusResponse(
        AiJobState status,
        boolean retryAllowed,
        OffsetDateTime retryAvailableAt
) {
}
