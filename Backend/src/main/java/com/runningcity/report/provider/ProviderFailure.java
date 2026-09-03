package com.runningcity.report.provider;

import java.util.Objects;

public record ProviderFailure(
        ProviderFailureCode code,
        boolean retryable,
        RetryAfterObservation retryAfter
) {
    public static final String CONTRACT_VERSION = "RCV2-PROVIDER-FAILURE-001";

    public ProviderFailure {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(retryAfter, "retryAfter");
        if (retryable != code.retryable()) {
            throw new IllegalArgumentException("retryability must match the stable code");
        }
    }
}
