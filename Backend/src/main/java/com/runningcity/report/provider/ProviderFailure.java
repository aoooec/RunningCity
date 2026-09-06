package com.runningcity.report.provider;

import java.util.Objects;

public record ProviderFailure(
        ProviderFailureCode code,
        boolean retryable,
        RetryAfterObservation retryAfter,
        ProviderValidationDetailCode validationDetailCode
) {
    public static final String CONTRACT_VERSION = "RCV2-PROVIDER-FAILURE-001";

    public ProviderFailure {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(retryAfter, "retryAfter");
        if (retryable != code.retryable()) {
            throw new IllegalArgumentException("retryability must match the stable code");
        }
        if (validationDetailCode != null
                && !validationDetailCode.isCompatibleWith(code)) {
            throw new IllegalArgumentException(
                    "validation detail must match the stable coarse code"
            );
        }
    }

    public ProviderFailure(
            ProviderFailureCode code,
            boolean retryable,
            RetryAfterObservation retryAfter
    ) {
        this(code, retryable, retryAfter, null);
    }

    public ProviderFailure withValidationDetail(
            ProviderValidationDetailCode validationDetail
    ) {
        return new ProviderFailure(code, retryable, retryAfter, validationDetail);
    }
}
