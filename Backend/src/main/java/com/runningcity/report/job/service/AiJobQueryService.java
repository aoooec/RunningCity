package com.runningcity.report.job.service;

import com.runningcity.report.dto.AiReportGenerationResponse;
import com.runningcity.report.coaching.activation.CoachingSessionLaneService;
import com.runningcity.run.port.RunCompletionJobPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
public class AiJobQueryService {
    private final JdbcClient jdbcClient;
    private final RunCompletionJobPort completionJobPort;
    private final CoachingSessionLaneService laneService;

    @Autowired
    public AiJobQueryService(
            JdbcClient jdbcClient,
            RunCompletionJobPort completionJobPort,
            CoachingSessionLaneService laneService
    ) {
        this.jdbcClient = jdbcClient;
        this.completionJobPort = completionJobPort;
        this.laneService = laneService;
    }

    @Transactional
    public AiReportGenerationResponse request(long userId, long sessionId) {
        if (laneService != null) {
            var lane = laneService.requireOwnedFinalized(userId, sessionId);
            laneService.rejectLegacyGenerationForCoaching(lane);
        }
        if (!ownsFinalizedSession(userId, sessionId)) {
            return AiReportGenerationResponse.notEligible();
        }
        Optional<String> report = storedReport(sessionId);
        if (report.isPresent()) {
            return AiReportGenerationResponse.recovered(report.orElseThrow());
        }
        Optional<AiReportGenerationResponse> existing = job(userId, sessionId);
        if (existing.isPresent()) {
            return existing.orElseThrow();
        }
        completionJobPort.onFinishedPhoneRun(sessionId);
        return job(userId, sessionId).orElseGet(AiReportGenerationResponse::notEligible);
    }

    private boolean ownsFinalizedSession(long userId, long sessionId) {
        return jdbcClient.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM run_session
                    WHERE session_id = :sessionId AND user_id = :userId
                      AND end_time IS NOT NULL
                )
                """).param("sessionId", sessionId).param("userId", userId)
                .query(Boolean.class).single();
    }

    private Optional<String> storedReport(long sessionId) {
        return jdbcClient.sql("""
                SELECT content FROM run_ai_report WHERE session_id = :sessionId
                """).param("sessionId", sessionId).query(String.class).optional();
    }

    private Optional<AiReportGenerationResponse> job(long userId, long sessionId) {
        return jdbcClient.sql("""
                SELECT job.state, job.last_error_code,
                       CASE WHEN job.state = 'SUCCEEDED' THEN report.content ELSE NULL END
                           AS content
                FROM ai_generation_job job
                LEFT JOIN run_ai_report report ON report.session_id = job.session_id
                WHERE job.user_id = :userId AND job.session_id = :sessionId
                  AND job.job_type = 'RUN_REPORT_COMPAT'
                """).param("userId", userId).param("sessionId", sessionId)
                .query((result, rowNumber) -> response(
                        result.getString("state"),
                        result.getString("last_error_code"),
                        result.getString("content")
                ))
                .optional();
    }

    private AiReportGenerationResponse response(
            String state,
            String errorCode,
            String content
    ) {
        if ("SUCCEEDED".equals(state) && content == null) {
            return new AiReportGenerationResponse(
                    "RECOVERY_CONTRACT", "FAILED_FINAL", "NONE",
                    "REPORT_MISSING_AFTER_SUCCESS", null
            );
        }
        String nextAction = switch (state) {
            case "WAITING_FOR_INPUTS" -> "WAIT_FOR_INPUTS";
            case "PENDING", "PROCESSING" -> "WAIT";
            case "FAILED_RETRYABLE" -> "WAIT_FOR_DURABLE_RETRY";
            default -> "NONE";
        };
        return new AiReportGenerationResponse(
                "RECOVERY_CONTRACT", state, nextAction, errorCode, content
        );
    }
}
