package com.runningcity.report.job.service;

import com.runningcity.report.job.domain.AiAttemptOutcome;
import com.runningcity.report.job.domain.AiJobState;
import com.runningcity.report.job.port.AiModelResult;
import com.runningcity.report.job.repository.AiGenerationJobClaimRepository.ClaimedJob;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

public final class AiJobAttemptService {
    private final JdbcClient jdbcClient;

    public AiJobAttemptService(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Transactional
    public void markProviderCallStarted(
            ClaimedJob claim,
            String workerId,
            Instant now
    ) {
        int updated = jdbcClient.sql("""
                UPDATE ai_generation_attempt attempt
                SET provider_call_count = 1, provider_call_started_at = :now
                FROM ai_generation_job job, ai_generation_input input
                WHERE attempt.attempt_id = :attemptId
                  AND attempt.job_id = job.job_id
                  AND attempt.input_id = input.input_id
                  AND job.job_id = :jobId AND job.state = 'PROCESSING'
                  AND job.lease_owner = :workerId AND job.lease_expires_at > :now
                  AND job.input_id = :inputId AND job.attempt_count = :attemptNo
                  AND input.schema_version = :schemaVersion
                  AND input.canonical_sha256 = :sha
                  AND attempt.outcome IS NULL AND attempt.provider_call_count = 0
                """).param("now", databaseTime(now))
                .param("attemptId", claim.attemptId())
                .param("jobId", claim.jobId())
                .param("workerId", workerId)
                .param("inputId", claim.inputId())
                .param("attemptNo", claim.attemptNo())
                .param("schemaVersion", claim.schemaVersion())
                .param("sha", claim.canonicalSha256()).update();
        requireSingleUpdate(updated, "provider call marker");
    }

    @Transactional
    public void completeFailure(
            ClaimedJob claim,
            String workerId,
            AiJobRetryPolicy.Decision decision,
            Instant now
    ) {
        if (decision.state() == AiJobState.FAILED_RETRYABLE) {
            completeRetryable(claim, workerId, decision, now);
        } else if (decision.state() == AiJobState.FAILED_FINAL) {
            completeFinal(claim, workerId, decision, now);
        } else {
            throw new IllegalArgumentException("failure decision must be terminal or retryable");
        }
    }

    @Transactional
    public AiJobState completeSuccess(
            ClaimedJob claim,
            String workerId,
            AiModelResult result,
            Instant now
    ) {
        return jdbcClient.sql("""
                WITH valid AS (
                    SELECT job.job_id, job.session_id, attempt.attempt_id
                    FROM ai_generation_job job
                    JOIN ai_generation_attempt attempt ON attempt.job_id = job.job_id
                    JOIN ai_generation_input input ON input.input_id = job.input_id
                    WHERE job.job_id = :jobId AND job.state = 'PROCESSING'
                      AND job.lease_owner = :workerId
                      AND job.lease_expires_at > :now
                      AND job.input_id = :inputId AND job.attempt_count = :attemptNo
                      AND attempt.attempt_id = :attemptId
                      AND attempt.input_id = job.input_id
                      AND attempt.outcome IS NULL AND attempt.provider_call_count = 1
                      AND input.schema_version = :schemaVersion
                      AND input.canonical_sha256 = :sha
                    FOR UPDATE OF job, attempt
                ), report_insert AS (
                    INSERT INTO run_ai_report (session_id, content, model)
                    SELECT valid.session_id, :content, :model FROM valid
                    ON CONFLICT (session_id) DO NOTHING
                    RETURNING id
                ), attempt_done AS (
                    UPDATE ai_generation_attempt attempt
                    SET outcome = CASE WHEN EXISTS (SELECT 1 FROM report_insert)
                                       THEN 'SUCCEEDED' ELSE 'FAILED_FINAL' END,
                        error_code = CASE WHEN EXISTS (SELECT 1 FROM report_insert)
                                          THEN NULL ELSE 'REPORT_ALREADY_EXISTS' END,
                        finished_at = :now
                    FROM valid
                    WHERE attempt.attempt_id = valid.attempt_id
                    RETURNING attempt.job_id
                ), job_done AS (
                    UPDATE ai_generation_job job
                    SET state = CASE WHEN EXISTS (SELECT 1 FROM report_insert)
                                     THEN 'SUCCEEDED' ELSE 'FAILED_FINAL' END,
                        last_error_code = CASE
                            WHEN EXISTS (SELECT 1 FROM report_insert)
                            THEN NULL ELSE 'REPORT_ALREADY_EXISTS' END,
                        completed_at = :now, next_attempt_at = NULL,
                        lease_owner = NULL, lease_expires_at = NULL,
                        updated_at = :now
                    FROM attempt_done
                    WHERE job.job_id = attempt_done.job_id
                    RETURNING job.state
                )
                SELECT state FROM job_done
                """).param("jobId", claim.jobId())
                .param("workerId", workerId)
                .param("now", databaseTime(now))
                .param("inputId", claim.inputId())
                .param("attemptNo", claim.attemptNo())
                .param("attemptId", claim.attemptId())
                .param("schemaVersion", claim.schemaVersion())
                .param("sha", claim.canonicalSha256())
                .param("content", result.content())
                .param("model", result.model())
                .query(String.class)
                .optional()
                .map(AiJobState::valueOf)
                .orElseThrow(() -> new ConcurrencyFailureException(
                        "success completion lost lease or input identity"
                ));
    }

    private void completeRetryable(
            ClaimedJob claim,
            String workerId,
            AiJobRetryPolicy.Decision decision,
            Instant now
    ) {
        int updated = jdbcClient.sql(completionSql(false))
                .param("outcome", AiAttemptOutcome.FAILED_RETRYABLE.name())
                .param("state", AiJobState.FAILED_RETRYABLE.name())
                .param("error", decision.errorCode().name())
                .param("nextAttemptAt", databaseTime(decision.nextAttemptAt()))
                .param("now", databaseTime(now))
                .param("attemptId", claim.attemptId())
                .param("jobId", claim.jobId())
                .param("workerId", workerId)
                .param("inputId", claim.inputId())
                .param("attemptNo", claim.attemptNo())
                .param("schemaVersion", claim.schemaVersion())
                .param("sha", claim.canonicalSha256()).update();
        requireSingleUpdate(updated, "retryable completion");
    }

    private void completeFinal(
            ClaimedJob claim,
            String workerId,
            AiJobRetryPolicy.Decision decision,
            Instant now
    ) {
        int updated = jdbcClient.sql(completionSql(true))
                .param("outcome", AiAttemptOutcome.FAILED_FINAL.name())
                .param("state", AiJobState.FAILED_FINAL.name())
                .param("error", decision.errorCode().name())
                .param("now", databaseTime(now))
                .param("attemptId", claim.attemptId())
                .param("jobId", claim.jobId())
                .param("workerId", workerId)
                .param("inputId", claim.inputId())
                .param("attemptNo", claim.attemptNo())
                .param("schemaVersion", claim.schemaVersion())
                .param("sha", claim.canonicalSha256()).update();
        requireSingleUpdate(updated, "final completion");
    }

    private String completionSql(boolean terminal) {
        String timing = terminal
                ? "next_attempt_at = NULL, completed_at = :now,"
                : "next_attempt_at = :nextAttemptAt, completed_at = NULL,";
        return """
                WITH attempt_done AS (
                    UPDATE ai_generation_attempt attempt
                    SET outcome = :outcome, error_code = :error, finished_at = :now
                    FROM ai_generation_job job, ai_generation_input input
                    WHERE attempt.attempt_id = :attemptId
                      AND attempt.job_id = job.job_id
                      AND attempt.input_id = input.input_id
                      AND job.job_id = :jobId AND job.state = 'PROCESSING'
                      AND job.lease_owner = :workerId
                      AND job.lease_expires_at > :now
                      AND job.input_id = :inputId AND job.attempt_count = :attemptNo
                      AND input.schema_version = :schemaVersion
                      AND input.canonical_sha256 = :sha
                      AND attempt.outcome IS NULL AND attempt.provider_call_count = 1
                    RETURNING attempt.job_id
                )
                UPDATE ai_generation_job job
                SET state = :state, last_error_code = :error,
                """ + timing + """
                    lease_owner = NULL, lease_expires_at = NULL, updated_at = :now
                FROM attempt_done
                WHERE job.job_id = attempt_done.job_id
                """;
    }

    private OffsetDateTime databaseTime(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }

    private void requireSingleUpdate(int updated, String operation) {
        if (updated != 1) {
            throw new ConcurrencyFailureException(operation + " lost lease or input identity");
        }
    }
}
