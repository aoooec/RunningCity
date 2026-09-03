package com.runningcity.report.coaching.output;

public final class CoachingOutputValidationException extends RuntimeException {
    private final ErrorCode errorCode;

    public CoachingOutputValidationException(ErrorCode errorCode) {
        super(errorCode.name());
        this.errorCode = errorCode;
    }

    public ErrorCode errorCode() {
        return errorCode;
    }

    public enum ErrorCode {
        VALIDATION_RESPONSE_TOO_LARGE,
        VALIDATION_RESPONSE_BOM,
        VALIDATION_RESPONSE_UTF8,
        VALIDATION_RESPONSE_BLANK,
        VALIDATION_RESPONSE_MALFORMED_JSON,
        VALIDATION_RESPONSE_DUPLICATE_KEY,
        VALIDATION_RESPONSE_TRAILING_TOKEN,
        VALIDATION_RESPONSE_SHAPE,
        VALIDATION_OUTPUT_BRANCH,
        VALIDATION_OUTPUT_TEXT,
        VALIDATION_OUTPUT_EVIDENCE,
        VALIDATION_OUTPUT_PROPOSAL_SHAPE,
        VALIDATION_OUTPUT_PROPOSAL_CONSTRAINT,
        VALIDATION_OUTPUT_TARGET_RANGE,
        VALIDATION_OUTPUT_TARGET_GRID
    }
}
