package com.runningcity.report.job.port;

import com.runningcity.report.job.domain.AiJobErrorCode;

public final class AiModelFailure extends RuntimeException {
    private final Kind kind;

    public AiModelFailure(Kind kind) {
        super(kind.name(), null, false, false);
        this.kind = kind;
    }

    public AiJobErrorCode errorCode() {
        return switch (kind) {
            case TIMEOUT -> AiJobErrorCode.PROVIDER_TIMEOUT;
            case RATE_LIMIT -> AiJobErrorCode.PROVIDER_RATE_LIMIT;
            case SERVER_5XX -> AiJobErrorCode.PROVIDER_5XX;
            case TEMPORARY_INFRASTRUCTURE -> AiJobErrorCode.INFRASTRUCTURE_TEMPORARY;
            case PERMANENT -> AiJobErrorCode.PROVIDER_PERMANENT;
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
