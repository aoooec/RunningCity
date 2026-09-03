package com.runningcity.report.provider;

public enum ProviderFailureCode {
    TRANSPORT_TIMEOUT(true),
    TRANSPORT_CONNECTION(true),
    HTTP_408(true),
    HTTP_429(true),
    HTTP_500(true),
    HTTP_502(true),
    HTTP_503(true),
    HTTP_504(true),
    AUTH(false),
    REQUEST_REJECTED(false),
    HTTP_409(false),
    HTTP_501(false),
    HTTP_505(false),
    REFUSAL(false),
    INCOMPLETE(false),
    CONTENT_MISSING(false),
    RESPONSE_SHAPE(false),
    VALIDATION_SCHEMA(false),
    VALIDATION_DOMAIN(false),
    ADAPTER_INTERNAL(false),
    UNKNOWN(false);

    private final boolean retryable;

    ProviderFailureCode(boolean retryable) {
        this.retryable = retryable;
    }

    public boolean retryable() {
        return retryable;
    }
}
