package com.runningcity.report.job.port;

import com.runningcity.report.job.domain.AiJobErrorCode;
import com.runningcity.report.job.domain.AiJobFailurePhase;
import com.runningcity.report.provider.ProviderValidationDetailCode;

public final class AiModelFailure extends RuntimeException {
    private final Kind kind;
    private final AiJobErrorCode errorCode;
    private final AiJobFailurePhase phase;
    private final ProviderValidationDetailCode validationDetailCode;
    private final boolean unexpectedInternal;

    public AiModelFailure(Kind kind) {
        this(kind, defaultErrorCode(kind), defaultPhase(kind), null, false);
    }

    public AiModelFailure(
            Kind kind,
            AiJobErrorCode errorCode,
            AiJobFailurePhase phase,
            ProviderValidationDetailCode validationDetailCode,
            boolean unexpectedInternal
    ) {
        super(errorCode.name(), null, false, false);
        this.kind = kind;
        this.errorCode = errorCode;
        this.phase = phase;
        this.validationDetailCode = validationDetailCode;
        this.unexpectedInternal = unexpectedInternal;
    }

    public AiJobErrorCode errorCode() {
        return errorCode;
    }

    public AiJobFailurePhase phase() {
        return phase;
    }

    public ProviderValidationDetailCode validationDetailCode() {
        return validationDetailCode;
    }

    public boolean unexpectedInternal() {
        return unexpectedInternal;
    }

    private static AiJobErrorCode defaultErrorCode(Kind kind) {
        return switch (kind) {
            case TIMEOUT -> AiJobErrorCode.PROVIDER_TIMEOUT;
            case RATE_LIMIT -> AiJobErrorCode.PROVIDER_RATE_LIMIT;
            case SERVER_5XX -> AiJobErrorCode.PROVIDER_5XX;
            case TEMPORARY_INFRASTRUCTURE -> AiJobErrorCode.INFRASTRUCTURE_TEMPORARY;
            case PERMANENT -> AiJobErrorCode.PROVIDER_PERMANENT;
        };
    }

    private static AiJobFailurePhase defaultPhase(Kind kind) {
        return switch (kind) {
            case TIMEOUT -> AiJobFailurePhase.READ;
            case TEMPORARY_INFRASTRUCTURE -> AiJobFailurePhase.CONNECT;
            default -> AiJobFailurePhase.RESPONSE;
        };
    }

    public enum Kind {
        TIMEOUT,
        RATE_LIMIT,
        SERVER_5XX,
        TEMPORARY_INFRASTRUCTURE,
        PERMANENT
    }
}
