package com.runningcity.run.reflection.controller;

import com.runningcity.auth.security.CurrentUser;
import com.runningcity.global.exception.BaseException;
import com.runningcity.global.response.ApiResponse;
import com.runningcity.global.response.CommonResponseCode;
import com.runningcity.report.coaching.readiness.CoachingReadinessRequestPort;
import com.runningcity.run.reflection.dto.RunReflectionRequest;
import com.runningcity.run.reflection.dto.RunReflectionResponse;
import com.runningcity.run.reflection.exception.RunReflectionResponseCode;
import com.runningcity.run.reflection.service.RunReflectionService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/v2/sessions/{sessionId}/reflection")
public class RunReflectionController {
    private final RunReflectionService service;
    private final CurrentUser currentUser;
    private final CoachingReadinessRequestPort coachingReadinessRequestPort;

    @Autowired
    public RunReflectionController(
            RunReflectionService service,
            CurrentUser currentUser,
            CoachingReadinessRequestPort coachingReadinessRequestPort
    ) {
        this.service = service;
        this.currentUser = currentUser;
        this.coachingReadinessRequestPort = coachingReadinessRequestPort;
    }

    public RunReflectionController(RunReflectionService service, CurrentUser currentUser) {
        this(service, currentUser, ignored -> { });
    }

    @GetMapping
    public ResponseEntity<ApiResponse<RunReflectionResponse>> get(
            @PathVariable long sessionId
    ) {
        RunReflectionResponse response = service.get(currentUser.requireUserId(), sessionId);
        return ResponseEntity.ok(ApiResponse.success(CommonResponseCode.SUCCESS, response));
    }

    @PutMapping
    public ResponseEntity<ApiResponse<RunReflectionResponse>> put(
            @PathVariable long sessionId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody RunReflectionRequest request
    ) {
        RunReflectionResponse response = service.put(
                currentUser.requireUserId(),
                sessionId,
                commandId(idempotencyKey),
                request
        );
        coachingReadinessRequestPort.afterSourceMayBeReady(sessionId);
        return ResponseEntity.ok(ApiResponse.success(CommonResponseCode.SUCCESS, response));
    }

    @PostMapping("/skip")
    public ResponseEntity<ApiResponse<RunReflectionResponse>> skip(
            @PathVariable long sessionId
    ) {
        RunReflectionService.SkipResult result = service.skip(
                currentUser.requireUserId(), sessionId
        );
        if (result.conflict()) {
            throw new BaseException(RunReflectionResponseCode.TERMINAL_CONFLICT);
        }
        coachingReadinessRequestPort.afterSourceMayBeReady(sessionId);
        return ResponseEntity.ok(ApiResponse.success(CommonResponseCode.SUCCESS, result.response()));
    }

    private UUID commandId(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException | NullPointerException invalid) {
            throw new BaseException(RunReflectionResponseCode.INVALID_IDEMPOTENCY_KEY);
        }
    }
}
