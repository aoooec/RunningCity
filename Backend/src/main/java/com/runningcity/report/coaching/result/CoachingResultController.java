package com.runningcity.report.coaching.result;

import com.runningcity.auth.security.CurrentUser;
import com.runningcity.global.response.ApiResponse;
import com.runningcity.global.response.CommonResponseCode;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/v2")
public class CoachingResultController {
    private final CoachingResultService service;
    private final CurrentUser currentUser;

    @GetMapping("/sessions/{sessionId}/coaching/result")
    public ResponseEntity<ApiResponse<CoachingResultResponse>> get(
            @PathVariable long sessionId
    ) {
        CoachingResultResponse response = service.get(
                currentUser.requireUserId(), sessionId
        );
        return ResponseEntity.ok(ApiResponse.success(CommonResponseCode.SUCCESS, response));
    }

    @GetMapping("/coaching/results/unseen")
    public ResponseEntity<ApiResponse<java.util.List<UnseenCoachingResultResponse>>> unseen() {
        var response = service.unseen(currentUser.requireUserId());
        return ResponseEntity.ok(ApiResponse.success(CommonResponseCode.SUCCESS, response));
    }
}
