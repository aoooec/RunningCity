package com.runningcity.report.coaching.decision;

import java.time.OffsetDateTime;

public record ReportOnlyMaintainResponse(
        String action,
        long missionId,
        String missionStatus,
        boolean noOp,
        OffsetDateTime maintainedAt
) {
}
