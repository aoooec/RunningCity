package com.runningcity.report.coaching.decision;

import com.runningcity.auth.security.CurrentUser;
import com.runningcity.global.response.ApiResponse;
import com.runningcity.global.response.CommonResponseCode;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequiredArgsConstructor
@RequestMapping("/v2/sessions/{sessionId}/coaching/result")
public class ReportOnlyMaintainController {
    private final ReportOnlyMaintainService service;
    private final CurrentUser currentUser;

    @PostMapping("/maintain")
    public ResponseEntity<ApiResponse<ReportOnlyMaintainResponse>> maintain(
            @PathVariable long sessionId
    ) {
        ReportOnlyMaintainResponse response = service.maintain(
                currentUser.requireUserId(), sessionId
        );
        return ResponseEntity.ok(ApiResponse.success(CommonResponseCode.SUCCESS, response));
    }
}
