package com.runningcity.run.analysis.distance;

public class DistanceSnapshotMaterializationException extends RuntimeException {

    private final ErrorCode errorCode;

    public DistanceSnapshotMaterializationException(ErrorCode errorCode) {
        super(errorCode.name());
        this.errorCode = errorCode;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }

    public enum ErrorCode {
        CONFLICT_PAYLOAD_MISMATCH,
        CONFLICT_ROW_NOT_VISIBLE
    }
}
