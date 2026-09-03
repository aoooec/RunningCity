package com.runningcity.run.controller;

import com.runningcity.auth.security.CurrentUser;
import com.runningcity.global.exception.BaseException;
import com.runningcity.global.response.ApiResponse;
import com.runningcity.global.response.CommonResponseCode;
import com.runningcity.report.service.AiGenerationModeRouter;
import com.runningcity.run.analysis.distance.DistanceSnapshotRequestPort;
import com.runningcity.run.dto.*;
import com.runningcity.run.exception.RunResponseCode;
import com.runningcity.run.reflection.port.ReflectionWaitStartPort;
import com.runningcity.run.service.RunService;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/sessions") // (global) context-path: /api/v1
public class RunController {
    private final RunService runService;
    private final AiGenerationModeRouter generationRouter;
    private final CurrentUser currentUser;
    private final DistanceSnapshotRequestPort distanceSnapshotRequestPort;
    private final ReflectionWaitStartPort reflectionWaitStartPort;

    @Autowired
    public RunController(
            RunService runService,
            AiGenerationModeRouter generationRouter,
            CurrentUser currentUser,
            DistanceSnapshotRequestPort distanceSnapshotRequestPort,
            ReflectionWaitStartPort reflectionWaitStartPort
    ) {
        this.runService = runService;
        this.generationRouter = generationRouter;
        this.currentUser = currentUser;
        this.distanceSnapshotRequestPort = distanceSnapshotRequestPort;
        this.reflectionWaitStartPort = reflectionWaitStartPort;
    }

    public RunController(
            RunService runService,
            AiGenerationModeRouter generationRouter,
            CurrentUser currentUser,
            DistanceSnapshotRequestPort distanceSnapshotRequestPort
    ) {
        this(
                runService,
                generationRouter,
                currentUser,
                distanceSnapshotRequestPort,
                ignored -> { }
        );
    }

    public RunController(
            RunService runService,
            AiGenerationModeRouter generationRouter,
            CurrentUser currentUser
        ) {
        this(
                runService,
                generationRouter,
                currentUser,
                ignored -> { },
                ignored -> { }
        );
    }
    // private static final long userId = 1L; // 로그인 없으니 임시 1 고정

    // RunController에 추가
    @PostMapping
    public ResponseEntity<ApiResponse<CreateSessionResponse>> createSession(
            @Valid @RequestBody CreateSessionRequest req,
            @RequestParam Long userId
            // @AuthenticationPrincipal UserDetails userDetails
    ) {
        long authenticatedUserId = requireMatchingUser(userId);
        CreateSessionResponse resp = runService.createSession(authenticatedUserId, req);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(CommonResponseCode.SUCCESS, resp));
    }

    /** 세션 종료 (모바일에서 Finish + 보상 1회 처리) */
    @PostMapping("/{sid}/finish")
    public ResponseEntity<ApiResponse<Void>> finish(
            @PathVariable("sid") long sessionId,
            @Valid @RequestBody FinishRequest req,
            @RequestParam Long userId
    ) {
        long authenticatedUserId = requireMatchingUser(userId);
        if (req.getRewards() != null) {
            throw new BaseException(RunResponseCode.CLIENT_REWARDS_NOT_ALLOWED);
        }
        RunService.FinishSessionOutcome outcome =
                runService.finishSession(authenticatedUserId, sessionId, req);
        if (outcome == RunService.FinishSessionOutcome.FIRST_APPLIED) {
            reflectionWaitStartPort.afterFirstAppliedPhoneFinish(sessionId);
            distanceSnapshotRequestPort.afterFirstAppliedPhoneFinish(sessionId);
            generationRouter.afterPhoneCompletion(authenticatedUserId, sessionId, req);
        }
        return ResponseEntity.ok(ApiResponse.success(CommonResponseCode.SUCCESS));
    }

    @PostMapping("/watch")
    public ResponseEntity<ApiResponse<Void>> uploadFromWatch(@Valid @RequestBody WatchUploadRequest req,
                                                             @RequestParam Long userId
                                                             //  @AuthenticationPrincipal UserDetails userDetails,
                                                             ) {
        // MVP: 인증 없음. 추후 JWT userId 매칭 추가.
        long sessionId = runService.uploadWatchOnce(userId, req);
        generationRouter.afterWatchUpload(userId, sessionId, req);
        return ResponseEntity.ok(ApiResponse.success(CommonResponseCode.SUCCESS));
    }

    private long requireMatchingUser(Long requestedUserId) {
        long authenticatedUserId = currentUser.requireUserId();
        if (requestedUserId == null || requestedUserId.longValue() != authenticatedUserId) {
            throw new BaseException(CommonResponseCode.FORBIDDEN);
        }
        return authenticatedUserId;
    }

}
