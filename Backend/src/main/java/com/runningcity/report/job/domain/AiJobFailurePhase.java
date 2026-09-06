package com.runningcity.report.job.domain;

public enum AiJobFailurePhase {
    QUEUE_START,
    AUDIT,
    CONNECT,
    READ,
    RESPONSE,
    SCHEMA,
    DOMAIN,
    PERSIST
}
