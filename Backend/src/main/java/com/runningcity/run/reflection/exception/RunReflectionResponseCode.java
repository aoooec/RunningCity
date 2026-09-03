package com.runningcity.run.reflection.exception;

import com.runningcity.global.response.BaseResponseCode;
import lombok.Getter;
import org.springframework.http.HttpStatus;

@Getter
public enum RunReflectionResponseCode implements BaseResponseCode {
    INVALID_IDEMPOTENCY_KEY(
            HttpStatus.BAD_REQUEST,
            "REFLECTION_4000",
            "유효한 Idempotency-Key가 필요합니다."
    ),
    RESOURCE_NOT_FOUND(
            HttpStatus.NOT_FOUND,
            "REFLECTION_4040",
            "회고를 작성할 수 있는 러닝 세션을 찾을 수 없습니다."
    ),
    COMMAND_CONFLICT(
            HttpStatus.CONFLICT,
            "REFLECTION_4090",
            "기존 회고 명령과 충돌합니다."
    ),
    TERMINAL_CONFLICT(
            HttpStatus.CONFLICT,
            "REFLECTION_4091",
            "이미 결정된 회고 상태와 충돌합니다."
    ),
    STATE_UNAVAILABLE(
            HttpStatus.SERVICE_UNAVAILABLE,
            "REFLECTION_5030",
            "회고 상태를 일시적으로 사용할 수 없습니다."
    );

    private final HttpStatus httpStatus;
    private final String code;
    private final String message;

    RunReflectionResponseCode(HttpStatus httpStatus, String code, String message) {
        this.httpStatus = httpStatus;
        this.code = code;
        this.message = message;
    }
}
