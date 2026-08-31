package com.runningcity.report.controller;

import com.runningcity.report.dto.AiReportGenerationResponse;
import com.runningcity.report.service.AiGenerationModeRouter;
import com.runningcity.report.service.ReportService;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AiReportGenerationControllerTest {
    private final AiGenerationModeRouter router = mock(AiGenerationModeRouter.class);
    private final ReportController controller = new ReportController(
            mock(ReportService.class), router
    );

    @Test
    void pendingAndRetryableReturnAccepted() {
        assertStatus("PENDING", 202);
        assertStatus("FAILED_RETRYABLE", 202);
    }

    @Test
    void successReturnsOkAndFinalOrIneligibleReturnsConflict() {
        assertStatus("SUCCEEDED", 200);
        assertStatus("WAITING_FOR_INPUTS", 409);
        assertStatus("FAILED_FINAL", 409);
        assertStatus("NOT_ELIGIBLE", 409);
    }

    @Test
    void legacyManualFailureKeepsTheExistingOkStatus() {
        when(router.manual(7L, 11L)).thenReturn(new AiReportGenerationResponse(
                "LEGACY", "FAILED_FINAL", "NONE", "LEGACY_NO_RESULT", null
        ));

        var result = controller.regenerateAiReport(7L, 11L);

        assertEquals(200, result.getStatusCode().value());
        assertEquals("LEGACY_NO_RESULT", result.getBody().getData().errorCode());
    }

    private void assertStatus(String state, int expected) {
        when(router.manual(7L, 11L)).thenReturn(new AiReportGenerationResponse(
                "RECOVERY_CONTRACT", state, "NONE", null, null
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
    }
}
