package com.runningcity.report.coaching.output;

import com.runningcity.report.coaching.envelope.DistanceEnvelopeResult;

public record ValidatedCoachingOutputV1(
        RunCoachingOutputV1 output,
        DistanceEnvelopeResult.NoProposalReason reportOnlyReason
) {
    public ValidatedCoachingOutputV1 {
        if ((output.resultKind() == RunCoachingOutputV1.ResultKind.REPORT_ONLY)
                != (reportOnlyReason != null)) {
            throw new IllegalArgumentException("report-only reason must be server-derived");
        }
    }
}
