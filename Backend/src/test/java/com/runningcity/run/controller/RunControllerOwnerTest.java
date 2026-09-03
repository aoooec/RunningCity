package com.runningcity.run.controller;

import com.runningcity.auth.security.CurrentUser;
import com.runningcity.global.exception.BaseException;
import com.runningcity.global.response.CommonResponseCode;
import com.runningcity.report.service.AiGenerationModeRouter;
import com.runningcity.run.analysis.distance.DistanceSnapshotRequestPort;
import com.runningcity.run.dto.CreateSessionRequest;
import com.runningcity.run.dto.CreateSessionResponse;
import com.runningcity.run.dto.FinishRequest;
import com.runningcity.run.reflection.port.ReflectionWaitStartPort;
import com.runningcity.run.service.RunService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RunControllerOwnerTest {
    @Test
    void compatibilityUserIdCannotOverrideAuthenticatedSubject() {
        RunService service = mock(RunService.class);
        AiGenerationModeRouter router = mock(AiGenerationModeRouter.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        when(currentUser.requireUserId()).thenReturn(7L);
        RunController controller = new RunController(service, router, currentUser);

        BaseException failure = assertThrows(
                BaseException.class,
                () -> controller.createSession(
                        CreateSessionRequest.builder()
                                .type("NORMAL")
                                .deviceType("PHONE")
                                .build(),
                        8L
                )
        );

        assertEquals(CommonResponseCode.FORBIDDEN, failure.getResponseCode());
        verify(service, never()).createSession(anyLong(), any());
    }

    @Test
    void authenticatedSubjectIsTheOnlyUserPassedToFinishFlow() {
        RunService service = mock(RunService.class);
        AiGenerationModeRouter router = mock(AiGenerationModeRouter.class);
        DistanceSnapshotRequestPort snapshotPort = mock(DistanceSnapshotRequestPort.class);
        ReflectionWaitStartPort reflectionPort = mock(ReflectionWaitStartPort.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        when(currentUser.requireUserId()).thenReturn(7L);
        RunController controller = new RunController(
                service, router, currentUser, snapshotPort, reflectionPort
        );
        FinishRequest request = new FinishRequest();
        when(service.finishSession(7L, 11L, request))
                .thenReturn(RunService.FinishSessionOutcome.FIRST_APPLIED);

        controller.finish(11L, request, 7L);

        verify(service).finishSession(7L, 11L, request);
        verify(reflectionPort).afterFirstAppliedPhoneFinish(11L);
        verify(snapshotPort).afterFirstAppliedPhoneFinish(11L);
        verify(router).afterPhoneCompletion(7L, 11L, request);
    }

    @Test
    void idempotentRetryReturnsSuccessWithoutRouterInvocation() {
        RunService service = mock(RunService.class);
        AiGenerationModeRouter router = mock(AiGenerationModeRouter.class);
        DistanceSnapshotRequestPort snapshotPort = mock(DistanceSnapshotRequestPort.class);
        ReflectionWaitStartPort reflectionPort = mock(ReflectionWaitStartPort.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        when(currentUser.requireUserId()).thenReturn(7L);
        RunController controller = new RunController(
                service, router, currentUser, snapshotPort, reflectionPort
        );
        FinishRequest request = new FinishRequest();
        when(service.finishSession(7L, 11L, request))
                .thenReturn(RunService.FinishSessionOutcome.IDEMPOTENT_RETRY);

        controller.finish(11L, request, 7L);

        verify(reflectionPort, never()).afterFirstAppliedPhoneFinish(anyLong());
        verify(snapshotPort, never()).afterFirstAppliedPhoneFinish(anyLong());
        verify(router, never()).afterPhoneCompletion(anyLong(), anyLong(), any());
    }

    @Test
    void clientRewardsStopBeforeServiceAndRouter() {
        RunService service = mock(RunService.class);
        AiGenerationModeRouter router = mock(AiGenerationModeRouter.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        when(currentUser.requireUserId()).thenReturn(7L);
        RunController controller = new RunController(service, router, currentUser);
        FinishRequest request = new FinishRequest();
        request.setRewards(new FinishRequest.Rewards());

        BaseException failure = assertThrows(
                BaseException.class,
                () -> controller.finish(11L, request, 7L)
        );

        assertEquals(
                com.runningcity.run.exception.RunResponseCode.CLIENT_REWARDS_NOT_ALLOWED,
                failure.getResponseCode()
        );
        verify(service, never()).finishSession(anyLong(), anyLong(), any());
        verify(router, never()).afterPhoneCompletion(anyLong(), anyLong(), any());
    }

    @Test
    void authenticatedSubjectIsTheOnlyUserPassedToCreateFlow() {
        RunService service = mock(RunService.class);
        AiGenerationModeRouter router = mock(AiGenerationModeRouter.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        when(currentUser.requireUserId()).thenReturn(7L);
        when(service.createSession(anyLong(), any()))
                .thenReturn(CreateSessionResponse.builder().sessionId(11L).build());
        RunController controller = new RunController(service, router, currentUser);
        CreateSessionRequest request = CreateSessionRequest.builder()
                .type("NORMAL")
                .deviceType("PHONE")
                .build();

        controller.createSession(request, 7L);

        verify(service).createSession(7L, request);
    }
}
