package com.runningcity.report.coaching.mission;

import com.runningcity.auth.security.CurrentUser;
import com.runningcity.global.response.ApiResponse;
import com.runningcity.global.response.CommonResponseCode;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v2/coaching/missions")
@RequiredArgsConstructor
public class CoachingMissionController {
    private final CoachingMissionService service;
    private final CurrentUser currentUser;

    @GetMapping("/active")
    public ResponseEntity<ApiResponse<CoachingMissionStateResponse>> getActive() {
        CoachingMissionStateResponse response = service.getActive(currentUser.requireUserId());
        return ResponseEntity.ok(ApiResponse.success(CommonResponseCode.SUCCESS, response));
    }
}
