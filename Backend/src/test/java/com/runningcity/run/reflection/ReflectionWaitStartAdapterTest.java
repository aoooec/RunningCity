package com.runningcity.run.reflection;

import com.runningcity.auth.security.CurrentUser;
import com.runningcity.report.service.AiGenerationModeRouter;
import com.runningcity.run.analysis.distance.DistanceSnapshotRequestPort;
import com.runningcity.run.controller.RunController;
import com.runningcity.run.dto.FinishRequest;
import com.runningcity.run.reflection.service.ReflectionWaitStartAdapter;
import com.runningcity.run.reflection.service.ReflectionWaitStarter;
import com.runningcity.run.service.RunService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ReflectionWaitStartAdapterTest {
    @Test
    void delegatesToIsolatedStarter() {
        ReflectionWaitStarter starter = mock(ReflectionWaitStarter.class);
        ReflectionWaitStartAdapter adapter = new ReflectionWaitStartAdapter(starter);

        adapter.afterFirstAppliedPhoneFinish(11L);

        verify(starter).start(11L);
    }

    @Test
    void bootstrapFailureCannotEscapeToFinishedRequest() {
        ReflectionWaitStarter starter = mock(ReflectionWaitStarter.class);
        doThrow(new IllegalStateException("private database detail"))
                .when(starter).start(11L);
        ReflectionWaitStartAdapter adapter = new ReflectionWaitStartAdapter(starter);

        assertDoesNotThrow(() -> adapter.afterFirstAppliedPhoneFinish(11L));
    }

    @Test
    void bootstrapFailureDoesNotChangeFirstAppliedFinishSuccessOrLaterAdapters() {
        RunService runService = mock(RunService.class);
        AiGenerationModeRouter router = mock(AiGenerationModeRouter.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        DistanceSnapshotRequestPort snapshot = mock(DistanceSnapshotRequestPort.class);
        ReflectionWaitStarter starter = mock(ReflectionWaitStarter.class);
        ReflectionWaitStartAdapter adapter = new ReflectionWaitStartAdapter(starter);
        FinishRequest request = new FinishRequest();
        when(currentUser.requireUserId()).thenReturn(7L);
        when(runService.finishSession(7L, 11L, request))
                .thenReturn(RunService.FinishSessionOutcome.FIRST_APPLIED);
        doThrow(new IllegalStateException("private database detail"))
                .when(starter).start(11L);
        RunController controller = new RunController(
                runService, router, currentUser, snapshot, adapter
        );

        assertDoesNotThrow(() -> controller.finish(11L, request, 7L));

        verify(snapshot).afterFirstAppliedPhoneFinish(11L);
        verify(router).afterPhoneCompletion(7L, 11L, request);
    }
}
