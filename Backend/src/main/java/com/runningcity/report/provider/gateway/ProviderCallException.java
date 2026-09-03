package com.runningcity.report.provider.gateway;

import com.runningcity.report.provider.ProviderFailure;

import java.util.Objects;

public final class ProviderCallException extends RuntimeException {
    private final ProviderFailure failure;

    public ProviderCallException(ProviderFailure failure) {
        super(Objects.requireNonNull(failure, "failure").code().name());
        this.failure = failure;
    }

    public ProviderFailure failure() {
        return failure;
    }
}
