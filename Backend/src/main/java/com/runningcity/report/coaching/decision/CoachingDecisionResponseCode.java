package com.runningcity.report.coaching.decision;

import com.runningcity.global.response.BaseResponseCode;
import lombok.Getter;
import org.springframework.http.HttpStatus;

@Getter
public enum CoachingDecisionResponseCode implements BaseResponseCode {
    INVALID_COMMAND(HttpStatus.BAD_REQUEST, "COACHING_4000", "유효하지 않은 코칭 결정입니다."),
    DECISION_CONFLICT(HttpStatus.CONFLICT, "COACHING_4091", "이미 다른 코칭 결정이 확정되었습니다."),
    MAINTAIN_UNAVAILABLE(HttpStatus.CONFLICT, "COACHING_4092", "이 제안은 이전 목표를 유지할 수 없습니다."),
    ACTIVE_MISSION_CONFLICT(HttpStatus.CONFLICT, "COACHING_4093", "활성 코칭 미션 상태가 변경되었습니다."),
    PROPOSAL_UNAVAILABLE(HttpStatus.CONFLICT, "COACHING_4094", "결정할 수 있는 코칭 제안이 없습니다."),
    DECISION_NOT_ALLOWED(HttpStatus.CONFLICT, "COACHING_4095", "이 코칭 결과에서는 해당 결정을 선택할 수 없습니다.");

    private final HttpStatus httpStatus;
    private final String code;
    private final String message;

    CoachingDecisionResponseCode(HttpStatus httpStatus, String code, String message) {
        this.httpStatus = httpStatus;
        this.code = code;
        this.message = message;
    }
}
