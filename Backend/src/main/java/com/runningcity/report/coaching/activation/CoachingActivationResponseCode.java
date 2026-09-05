package com.runningcity.report.coaching.activation;

import com.runningcity.global.response.BaseResponseCode;
import lombok.Getter;
import org.springframework.http.HttpStatus;

@Getter
public enum CoachingActivationResponseCode implements BaseResponseCode {
    LEGACY_GENERATION_DISABLED(
            HttpStatus.CONFLICT,
            "COACHING_4090",
            "코칭 세션에서는 기존 AI 리포트를 생성할 수 없습니다."
    );

    private final HttpStatus httpStatus;
    private final String code;
    private final String message;

    CoachingActivationResponseCode(HttpStatus httpStatus, String code, String message) {
        this.httpStatus = httpStatus;
        this.code = code;
        this.message = message;
    }
}
