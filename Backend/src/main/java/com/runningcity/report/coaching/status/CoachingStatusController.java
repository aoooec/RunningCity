package com.runningcity.report.coaching.status;

import com.runningcity.auth.security.CurrentUser;
import com.runningcity.global.response.ApiResponse;
import com.runningcity.global.response.CommonResponseCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v2/sessions/{sessionId}/coaching")
public class CoachingStatusController {
    private final CoachingStatusService service;
    private final CurrentUser currentUser;

    public CoachingStatusController(CoachingStatusService service, CurrentUser currentUser) {
        this.service = service;
        this.currentUser = currentUser;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<CoachingStatusResponse>> get(
            @PathVariable long sessionId
    ) {
        CoachingStatusResponse response = service.get(
                currentUser.requireUserId(), sessionId
        );
        return ResponseEntity.ok(ApiResponse.success(CommonResponseCode.SUCCESS, response));
    }

    @PostMapping("/retry")
    public ResponseEntity<ApiResponse<CoachingStatusResponse>> retry(
            @PathVariable long sessionId
    ) {
        CoachingStatusResponse response = service.retry(
                currentUser.requireUserId(), sessionId
        );
        return ResponseEntity.ok(ApiResponse.success(CommonResponseCode.SUCCESS, response));
    }
}
