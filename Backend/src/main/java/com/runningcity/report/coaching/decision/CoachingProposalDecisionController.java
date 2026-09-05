package com.runningcity.report.coaching.decision;

import com.runningcity.auth.security.CurrentUser;
import com.runningcity.global.response.ApiResponse;
import com.runningcity.global.response.CommonResponseCode;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/v2/sessions/{sessionId}/coaching/proposal")
@RequiredArgsConstructor
public class CoachingProposalDecisionController {
    private final CoachingProposalDecisionService service;
    private final CurrentUser currentUser;

    @PostMapping("/decision")
    public ResponseEntity<ApiResponse<CoachingProposalDecisionResponse>> decide(
            @PathVariable long sessionId,
            @Valid @RequestBody CoachingProposalDecisionRequest request
    ) {
        CoachingProposalDecisionResponse response = service.decide(
                currentUser.requireUserId(), sessionId, request
        );
        return ResponseEntity.ok(ApiResponse.success(CommonResponseCode.SUCCESS, response));
    }
}
