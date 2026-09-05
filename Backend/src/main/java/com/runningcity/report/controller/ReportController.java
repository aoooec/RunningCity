package com.runningcity.report.controller;

import com.runningcity.auth.security.CurrentUser;
import com.runningcity.global.exception.BaseException;
import com.runningcity.global.response.ApiResponse;
import com.runningcity.global.response.CommonResponseCode;
import com.runningcity.report.dto.ReportDetailResponse;
import com.runningcity.report.dto.AiReportGenerationResponse;
import com.runningcity.report.exception.ReportResponseCode;
import com.runningcity.report.service.AiGenerationModeRouter;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import com.runningcity.report.dto.ReportResponse;
import com.runningcity.report.service.ReportService;

@RestController
@RequestMapping("/report")   // ← 여기만 바꿈
public class ReportController {

    private final ReportService reportService;
    // private static final long userId = 1L;
    private final AiGenerationModeRouter generationRouter;
    private final CurrentUser currentUser;

    @Autowired
    public ReportController(
            ReportService reportService,
            AiGenerationModeRouter generationRouter,
            CurrentUser currentUser
    ) {
        this.reportService = reportService;
        this.generationRouter = generationRouter;
        this.currentUser = currentUser;
    }

    @GetMapping    // ← /report?userId=...&year=...&month=...
    public ReportResponse getMonthly(
            @RequestParam Long userId,
            @RequestParam int year,
            @RequestParam int month
            // ,@AuthenticationPrincipal UserDetails userDetails
    ) {
        return reportService.getMonthly(requireMatchingUser(userId), year, month);
    }


    @GetMapping("/{sid}")
    public ResponseEntity<ApiResponse<ReportDetailResponse>> getReportDetail(
            @RequestParam Long userId,
            @PathVariable("sid") Long sessionId
            // ,@AuthenticationPrincipal(expression = "userId") Long userId // 프로젝트에 맞춰 수정
    ) {
        ReportDetailResponse data = reportService.getReportDetail(
                requireMatchingUser(userId), sessionId
        );
        return ResponseEntity.ok(ApiResponse.success(CommonResponseCode.SUCCESS, data));
    }

    /**
     * AI 리포트만 생성하는 엔드포인트 (런 세션 종료시 생성 실패한 경우)
     * */
    @PostMapping("/{sid}/ai")
    public ResponseEntity<ApiResponse<AiReportGenerationResponse>> regenerateAiReport(
            @RequestParam Long userId,
            @PathVariable("sid") Long sessionId
    ) {
        long authenticatedUserId = currentUser.requireUserId();
        if (userId == null || userId.longValue() != authenticatedUserId) {
            throw new BaseException(CommonResponseCode.FORBIDDEN);
        }
        AiReportGenerationResponse response = generationRouter.manual(
                authenticatedUserId, sessionId
        );
        int status = "LEGACY".equals(response.mode()) ? 200 : switch (response.state()) {
            case "PENDING", "PROCESSING", "FAILED_RETRYABLE" -> 202;
            case "WAITING_FOR_INPUTS", "NOT_ELIGIBLE", "FAILED_FINAL" -> 409;
            default -> 200;
        };
        var responseCode = switch (status) {
            case 202 -> ReportResponseCode.AI_GENERATION_ACCEPTED;
            case 409 -> ReportResponseCode.AI_GENERATION_CONFLICT;
            default -> CommonResponseCode.SUCCESS;
        };
        return ResponseEntity.status(status)
                .body(ApiResponse.success(responseCode, response));
    }

    private long requireMatchingUser(Long requestedUserId) {
        long authenticatedUserId = currentUser.requireUserId();
        if (requestedUserId == null || requestedUserId.longValue() != authenticatedUserId) {
            throw new BaseException(CommonResponseCode.FORBIDDEN);
        }
        return authenticatedUserId;
    }
}
