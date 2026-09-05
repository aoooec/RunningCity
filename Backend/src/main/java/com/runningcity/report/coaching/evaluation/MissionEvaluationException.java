package com.runningcity.report.coaching.evaluation;

public final class MissionEvaluationException extends RuntimeException {
    private final String errorCode;

    public MissionEvaluationException(String errorCode) {
        super(errorCode);
        this.errorCode = errorCode;
    }

    public String getErrorCode() {
        return errorCode;
    }
}
