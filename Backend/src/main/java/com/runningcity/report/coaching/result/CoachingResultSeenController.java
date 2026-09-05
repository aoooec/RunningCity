package com.runningcity.report.coaching.result;

import com.runningcity.auth.security.CurrentUser;
import com.runningcity.global.response.ApiResponse;
import com.runningcity.global.response.CommonResponseCode;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/v2/sessions/{sessionId}/coaching/result")
public class CoachingResultSeenController {
    private final CoachingResultSeenService service;
    private final CurrentUser currentUser;

    @PutMapping("/seen")
    public ResponseEntity<ApiResponse<CoachingResultSeenResponse>> markSeen(
            @PathVariable long sessionId
    ) {
        CoachingResultSeenResponse response = service.markSeen(
                currentUser.requireUserId(), sessionId
        );
        return ResponseEntity.ok(ApiResponse.success(CommonResponseCode.SUCCESS, response));
    }
}
