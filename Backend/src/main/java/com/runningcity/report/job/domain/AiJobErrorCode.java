package com.runningcity.report.job.domain;

public enum AiJobErrorCode {
    INPUT_INVALID(false),
    PROVIDER_TIMEOUT(true),
    PROVIDER_RATE_LIMIT(true),
    PROVIDER_5XX(true),
    INFRASTRUCTURE_TEMPORARY(true),
    PROVIDER_PERMANENT(false),
    BLANK_RESPONSE(false),
    VALIDATION_SCHEMA(false),
    VALIDATION_DOMAIN(false),
    COACHING_RESULT_ALREADY_EXISTS(false),
    REPORT_ALREADY_EXISTS(false),
    RETRY_EXHAUSTED_TIMEOUT(false),
    RETRY_EXHAUSTED_RATE_LIMIT(false),
    RETRY_EXHAUSTED_PROVIDER_5XX(false),
    RETRY_EXHAUSTED_INFRASTRUCTURE(false);

    private final boolean transientFailure;

    AiJobErrorCode(boolean transientFailure) {
        this.transientFailure = transientFailure;
    }

    public boolean isTransientFailure() {
        return transientFailure;
    }
}
