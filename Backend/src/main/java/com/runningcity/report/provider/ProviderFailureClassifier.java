package com.runningcity.report.provider;

import java.util.Objects;

public final class ProviderFailureClassifier {
    public ProviderFailure classify(
            ProviderFailureSignal signal,
            Integer httpStatus,
            RetryAfterObservation retryAfter
    ) {
        ProviderFailureCode code = switch (signal == null ? ProviderFailureSignal.UNKNOWN : signal) {
            case TRANSPORT_TIMEOUT -> ProviderFailureCode.TRANSPORT_TIMEOUT;
            case TRANSPORT_CONNECTION -> ProviderFailureCode.TRANSPORT_CONNECTION;
            case HTTP_STATUS -> httpCode(httpStatus);
            case REFUSAL -> ProviderFailureCode.REFUSAL;
            case INCOMPLETE -> ProviderFailureCode.INCOMPLETE;
            case CONTENT_MISSING -> ProviderFailureCode.CONTENT_MISSING;
            case RESPONSE_SHAPE -> ProviderFailureCode.RESPONSE_SHAPE;
            case VALIDATION_SCHEMA -> ProviderFailureCode.VALIDATION_SCHEMA;
            case VALIDATION_DOMAIN -> ProviderFailureCode.VALIDATION_DOMAIN;
            case ADAPTER_INTERNAL -> ProviderFailureCode.ADAPTER_INTERNAL;
            case UNKNOWN -> ProviderFailureCode.UNKNOWN;
        };
        return new ProviderFailure(code, code.retryable(), Objects.requireNonNull(retryAfter));
    }

    private ProviderFailureCode httpCode(Integer status) {
        if (status == null) {
            return ProviderFailureCode.UNKNOWN;
        }
        return switch (status) {
            case 400, 422 -> ProviderFailureCode.REQUEST_REJECTED;
            case 401, 403 -> ProviderFailureCode.AUTH;
            case 408 -> ProviderFailureCode.HTTP_408;
            case 409 -> ProviderFailureCode.HTTP_409;
            case 429 -> ProviderFailureCode.HTTP_429;
            case 500 -> ProviderFailureCode.HTTP_500;
            case 501 -> ProviderFailureCode.HTTP_501;
            case 502 -> ProviderFailureCode.HTTP_502;
            case 503 -> ProviderFailureCode.HTTP_503;
            case 504 -> ProviderFailureCode.HTTP_504;
            case 505 -> ProviderFailureCode.HTTP_505;
            default -> ProviderFailureCode.UNKNOWN;
        };
    }
}
