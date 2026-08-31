package com.runningcity.report.job.domain;

public enum AiJobState {
    WAITING_FOR_INPUTS,
    PENDING,
    PROCESSING,
    SUCCEEDED,
    FAILED_RETRYABLE,
    FAILED_FINAL
}
