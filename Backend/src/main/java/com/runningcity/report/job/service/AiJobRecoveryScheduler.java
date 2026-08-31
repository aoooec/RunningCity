package com.runningcity.report.job.service;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

public final class AiJobRecoveryScheduler {
    private final JdbcClient jdbcClient;

    public AiJobRecoveryScheduler(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Transactional
    public int releaseDueRetries(Instant now) {
        return jdbcClient.sql("""
                UPDATE ai_generation_job
                SET state = 'PENDING', next_attempt_at = NULL, updated_at = :now
                WHERE state = 'FAILED_RETRYABLE' AND next_attempt_at <= :now
                """).param("now", databaseTime(now)).update();
    }

    @Transactional
    public int recoverExpiredLeases(Instant now) {
        return jdbcClient.sql("""
                WITH expired AS (
                    SELECT job_id, attempt_count, max_attempts
                    FROM ai_generation_job
                    WHERE state = 'PROCESSING' AND lease_expires_at <= :now
                    FOR UPDATE SKIP LOCKED
                ), attempt_done AS (
                    UPDATE ai_generation_attempt attempt
                    SET outcome = 'LEASE_EXPIRED',
                        error_code = 'INFRASTRUCTURE_TEMPORARY',
                        finished_at = :now
                    FROM expired
                    WHERE attempt.job_id = expired.job_id
                      AND attempt.attempt_no = expired.attempt_count
                      AND attempt.outcome IS NULL
                    RETURNING attempt.job_id
                ), recovered AS (
                    UPDATE ai_generation_job job
                    SET state = CASE WHEN job.attempt_count >= job.max_attempts
                                     THEN 'FAILED_FINAL' ELSE 'PENDING' END,
                        last_error_code = CASE
                            WHEN job.attempt_count >= job.max_attempts
                            THEN 'RETRY_EXHAUSTED_INFRASTRUCTURE'
                            ELSE 'INFRASTRUCTURE_TEMPORARY' END,
                        completed_at = CASE WHEN job.attempt_count >= job.max_attempts
                                            THEN :now ELSE NULL END,
                        next_attempt_at = NULL,
                        lease_owner = NULL, lease_expires_at = NULL,
                        updated_at = :now
                    FROM attempt_done
                    WHERE job.job_id = attempt_done.job_id
                    RETURNING job.job_id
                )
                SELECT count(*) FROM recovered
                """).param("now", databaseTime(now)).query(Integer.class).single();
    }

    private OffsetDateTime databaseTime(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }
}
