package com.runningcity.run.analysis.distance;

import com.runningcity.auth.security.CurrentUser;
import com.runningcity.report.coaching.evaluation.MissionEvaluationRequestPort;
import com.runningcity.report.coaching.readiness.CoachingReadinessRequestPort;
import com.runningcity.report.service.AiGenerationModeRouter;
import com.runningcity.run.controller.RunController;
import com.runningcity.run.dto.FinishRequest;
import com.runningcity.run.service.RunService;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DistanceSnapshotAfterCommitAdapterTest {

    @Test
    void successfulMaterializationRequestsReadinessAfterTransactionReturns() {
        DistanceSnapshotMaterializer materializer = mock(DistanceSnapshotMaterializer.class);
        MissionEvaluationRequestPort evaluation = mock(MissionEvaluationRequestPort.class);
        CoachingReadinessRequestPort readiness = mock(CoachingReadinessRequestPort.class);
        when(materializer.materialize(11L)).thenReturn(
                Optional.of(mock(DistanceAnalysisSnapshot.class))
        );
        DistanceSnapshotAfterCommitAdapter adapter =
                new DistanceSnapshotAfterCommitAdapter(materializer, evaluation, readiness);

        adapter.afterFirstAppliedPhoneFinish(11L);

        var ordered = inOrder(materializer, evaluation, readiness);
        ordered.verify(materializer).materialize(11L);
        ordered.verify(evaluation).afterDistanceSnapshotReady(11L);
        ordered.verify(readiness).afterSourceMayBeReady(11L);
    }

    @Test
    void conflictPayloadMismatchStopsEvaluationAndReadinessWithoutEscaping() {
        DistanceSnapshotMaterializer materializer = mock(DistanceSnapshotMaterializer.class);
        MissionEvaluationRequestPort evaluation = mock(MissionEvaluationRequestPort.class);
        CoachingReadinessRequestPort readiness = mock(CoachingReadinessRequestPort.class);
        DistanceSnapshotAfterCommitAdapter adapter =
                new DistanceSnapshotAfterCommitAdapter(materializer, evaluation, readiness);
        when(materializer.materialize(11L)).thenThrow(
                new DistanceSnapshotMaterializationException(
                        DistanceSnapshotMaterializationException.ErrorCode
                                .CONFLICT_PAYLOAD_MISMATCH
                )
        );

        assertDoesNotThrow(() -> adapter.afterFirstAppliedPhoneFinish(11L));
        verifyNoInteractions(evaluation, readiness);
    }

    @Test
    void infrastructureFailureDoesNotChangeSuccessfulFinishResponse() {
        RunService service = mock(RunService.class);
        AiGenerationModeRouter router = mock(AiGenerationModeRouter.class);
        CurrentUser currentUser = mock(CurrentUser.class);
        DistanceSnapshotMaterializer materializer = mock(DistanceSnapshotMaterializer.class);
        DistanceSnapshotAfterCommitAdapter adapter =
                new DistanceSnapshotAfterCommitAdapter(materializer);
        RunController controller = new RunController(service, router, currentUser, adapter);
        FinishRequest request = new FinishRequest();
        when(currentUser.requireUserId()).thenReturn(7L);
        when(service.finishSession(7L, 11L, request))
                .thenReturn(RunService.FinishSessionOutcome.FIRST_APPLIED);
        when(materializer.materialize(11L)).thenThrow(new IllegalStateException("database"));

        ResponseEntity<?> response = controller.finish(11L, request, 7L);

        assertEquals(200, response.getStatusCode().value());
        verify(router).afterPhoneCompletion(7L, 11L, request);
    }
}
