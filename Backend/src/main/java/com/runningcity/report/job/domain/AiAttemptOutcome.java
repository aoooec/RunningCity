package com.runningcity.report.job.domain;

public enum AiAttemptOutcome {
    SUCCEEDED,
    FAILED_RETRYABLE,
    FAILED_FINAL,
    LEASE_EXPIRED
}
