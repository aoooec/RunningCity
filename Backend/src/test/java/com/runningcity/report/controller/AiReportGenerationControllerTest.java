package com.runningcity.report.controller;

import com.runningcity.auth.security.CurrentUser;
import com.runningcity.global.exception.BaseException;
import com.runningcity.report.dto.AiReportGenerationResponse;
import com.runningcity.report.service.AiGenerationModeRouter;
import com.runningcity.report.service.ReportService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AiReportGenerationControllerTest {
    private final AiGenerationModeRouter router = mock(AiGenerationModeRouter.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final ReportController controller = new ReportController(
            mock(ReportService.class), router, currentUser
    );

    AiReportGenerationControllerTest() {
        when(currentUser.requireUserId()).thenReturn(7L);
    }

    @Test
    void queryUserMustMatchAuthenticatedPrincipal() {
        assertThrows(
                BaseException.class,
                () -> controller.regenerateAiReport(8L, 11L)
        );
    }

    @Test
    void runnableStatesReturnAcceptedWithStableDataContract() {
        assertRecovery("PENDING", "WAIT", null, 202);
        assertRecovery("PROCESSING", "WAIT", null, 202);
        assertRecovery(
                "FAILED_RETRYABLE", "WAIT_FOR_DURABLE_RETRY", "PROVIDER_5XX", 202
        );
    }

    @Test
    void nonRunnableStatesReturnConflictWithStableDataContract() {
        assertRecovery("WAITING_FOR_INPUTS", "WAIT_FOR_INPUTS", null, 409);
        assertRecovery("FAILED_FINAL", "NONE", "ATTEMPTS_EXHAUSTED", 409);
        assertRecovery("NOT_ELIGIBLE", "NONE", "NOT_ELIGIBLE", 409);
        assertRecovery(
                "FAILED_FINAL", "NONE", "REPORT_MISSING_AFTER_SUCCESS", 409
        );
    }

    @Test
    void successfulRecoveryReturnsOkWithStableDataContract() {
        assertRecovery("SUCCEEDED", "NONE", null, 200);
    }

    @Test
    void legacyManualFailureKeepsTheExistingOkStatus() {
        when(router.manual(7L, 11L)).thenReturn(new AiReportGenerationResponse(
                "LEGACY", "FAILED_FINAL", "NONE", "LEGACY_NO_RESULT", null
        ));

        var result = controller.regenerateAiReport(7L, 11L);

        assertEquals(200, result.getStatusCode().value());
        assertEquals(200, result.getBody().getStatus());
        assertEquals("COMMON_2000", result.getBody().getCode());
        assertEquals("요청이 성공적으로 처리되었습니다.", result.getBody().getMessage());
        assertEquals("FAILED_FINAL", result.getBody().getData().state());
        assertEquals("NONE", result.getBody().getData().nextAction());
        assertEquals("LEGACY_NO_RESULT", result.getBody().getData().errorCode());
    }

    private void assertRecovery(
            String state,
            String nextAction,
            String errorCode,
            int expected
    ) {
        when(router.manual(7L, 11L)).thenReturn(new AiReportGenerationResponse(
                "RECOVERY_CONTRACT", state, nextAction, errorCode, null
        ));
        var result = controller.regenerateAiReport(7L, 11L);
        assertEquals(expected, result.getStatusCode().value());
        assertEquals(expected, result.getBody().getStatus());
        assertEquals(
                switch (expected) {
                    case 202 -> "REPORT_2020";
                    case 409 -> "REPORT_4090";
                    default -> "COMMON_2000";
                },
                result.getBody().getCode()
        );
        assertEquals(
                switch (expected) {
                    case 202 -> "AI 리포트 생성을 처리 중입니다.";
                    case 409 -> "AI 리포트를 생성할 수 없습니다.";
                    default -> "요청이 성공적으로 처리되었습니다.";
                },
                result.getBody().getMessage()
        );
        assertEquals(state, result.getBody().getData().state());
        assertEquals(nextAction, result.getBody().getData().nextAction());
        assertEquals(errorCode, result.getBody().getData().errorCode());
    }
}
