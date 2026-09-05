package com.runningcity.report.coaching.session;

import com.runningcity.auth.security.CurrentUser;
import com.runningcity.global.response.ApiResponse;
import com.runningcity.global.response.CommonResponseCode;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v2/coaching/sessions")
@RequiredArgsConstructor
public class CoachingActiveSessionController {
    private final CoachingActiveSessionService service;
    private final CurrentUser currentUser;

    @GetMapping("/current")
    public ResponseEntity<ApiResponse<CurrentCoachingSessionResponse>> current() {
        return ResponseEntity.ok(ApiResponse.success(
                CommonResponseCode.SUCCESS,
                service.current(currentUser.requireUserId())
        ));
    }

    @PostMapping("/{sessionId}/cancel")
    public ResponseEntity<ApiResponse<CancelCoachingSessionResponse>> cancel(
            @PathVariable long sessionId
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                CommonResponseCode.SUCCESS,
                service.cancel(currentUser.requireUserId(), sessionId)
        ));
    }
}
