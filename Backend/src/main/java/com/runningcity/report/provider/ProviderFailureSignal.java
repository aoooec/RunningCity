package com.runningcity.report.provider;

public enum ProviderFailureSignal {
    TRANSPORT_TIMEOUT,
    TRANSPORT_CONNECTION,
    HTTP_STATUS,
    REFUSAL,
    INCOMPLETE,
    CONTENT_MISSING,
    RESPONSE_SHAPE,
    VALIDATION_SCHEMA,
    VALIDATION_DOMAIN,
    ADAPTER_INTERNAL,
    UNKNOWN
}
