package com.runningcity.report.coaching.readiness;

public final class CoachingReadinessActivationException extends RuntimeException {
    private final ErrorCode errorCode;

    public CoachingReadinessActivationException(ErrorCode errorCode) {
        super(errorCode.name());
        this.errorCode = errorCode;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }

    public enum ErrorCode {
        CONFLICT_ROW_NOT_VISIBLE,
        CONFLICT_PAYLOAD_MISMATCH
    }
}
