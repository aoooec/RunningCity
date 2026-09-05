package com.runningcity.report.controller;

import com.runningcity.auth.security.CurrentUser;
import com.runningcity.global.exception.BaseException;
import com.runningcity.global.response.CommonResponseCode;
import com.runningcity.report.service.AiGenerationModeRouter;
import com.runningcity.report.service.ReportService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ReportOwnerControllerTest {
    private final ReportService service = mock(ReportService.class);
    private final CurrentUser currentUser = mock(CurrentUser.class);
    private final ReportController controller = new ReportController(
            service, mock(AiGenerationModeRouter.class), currentUser
    );

    @BeforeEach
    void authenticate() {
        when(currentUser.requireUserId()).thenReturn(7L);
    }

    @Test
    void monthlyQueryUserMustMatchAuthenticatedPrincipal() {
        BaseException failure = assertThrows(
                BaseException.class,
                () -> controller.getMonthly(8L, 2026, 9)
        );

        assertEquals(CommonResponseCode.FORBIDDEN, failure.getResponseCode());
        verify(service, never()).getMonthly(8L, 2026, 9);
    }

    @Test
    void detailQueryUserMustMatchAuthenticatedPrincipal() {
        BaseException failure = assertThrows(
                BaseException.class,
                () -> controller.getReportDetail(8L, 11L)
        );

        assertEquals(CommonResponseCode.FORBIDDEN, failure.getResponseCode());
        verify(service, never()).getReportDetail(8L, 11L);
    }

    @Test
    void authenticatedIdentityIsPassedToMonthlyAndDetailQueries() {
        controller.getMonthly(7L, 2026, 9);
        controller.getReportDetail(7L, 11L);

        verify(service).getMonthly(7L, 2026, 9);
        verify(service).getReportDetail(7L, 11L);
    }
}
