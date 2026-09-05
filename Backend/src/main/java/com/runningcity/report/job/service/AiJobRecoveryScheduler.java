package com.runningcity.report.job.service;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

public class AiJobRecoveryScheduler {
    private final JdbcClient jdbcClient;

    public AiJobRecoveryScheduler(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Transactional
    public int releaseDueRetries(Instant now) {
        return releaseDueRetries(now, Scope.ALL);
    }

    @Transactional
    public int releaseDueLegacyRetries(Instant now) {
        return releaseDueRetries(now, Scope.LEGACY);
    }

    @Transactional
    public int releaseDueCoachingRetries(Instant now) {
        return releaseDueRetries(now, Scope.COACHING);
    }

    private int releaseDueRetries(Instant now, Scope requestedScope) {
        String scope = scopePredicate(requestedScope);
        return jdbcClient.sql("""
                UPDATE ai_generation_job job
                SET state = 'PENDING', next_attempt_at = NULL, updated_at = :now
                WHERE job.state = 'FAILED_RETRYABLE' AND job.next_attempt_at <= :now
                """ + scope)
                .param("now", databaseTime(now)).update();
    }

    private String scopePredicate(Scope requestedScope) {
        if (requestedScope == Scope.ALL) {
            return "";
        }
        String jobType = requestedScope == Scope.COACHING
                ? "RUN_COACHING_V1" : "RUN_REPORT_COMPAT";
        String lanePredicate = requestedScope == Scope.COACHING
                ? "session.coaching_generation_lane = 'COACHING_V1'"
                : "session.coaching_generation_lane IS NULL";
        return """
                AND job.job_type = '%s'
                AND EXISTS (
                    SELECT 1 FROM run_session session
                    WHERE session.session_id = job.session_id
                      AND session.user_id = job.user_id
                      AND %s
                )
                """.formatted(jobType, lanePredicate);
    }

    @Transactional
    public int recoverExpiredLeases(Instant now) {
        return recoverExpiredLeases(now, Scope.ALL);
    }

    @Transactional
    public int recoverExpiredLegacyLeases(Instant now) {
        return recoverExpiredLeases(now, Scope.LEGACY);
    }

    @Transactional
    public int recoverExpiredCoachingLeases(Instant now) {
        return recoverExpiredLeases(now, Scope.COACHING);
    }

    private int recoverExpiredLeases(Instant now, Scope requestedScope) {
        String scope = scopePredicate(requestedScope);
        String sql = """
                WITH expired AS (
                    SELECT job.job_id, job.attempt_count, job.max_attempts
                    FROM ai_generation_job job
                    WHERE job.state = 'PROCESSING' AND job.lease_expires_at <= :now
                """ + scope + """
                    FOR UPDATE OF job SKIP LOCKED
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
                """;
        return jdbcClient.sql(sql).param("now", databaseTime(now))
                .query(Integer.class).single();
    }

    private OffsetDateTime databaseTime(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }

    private enum Scope {
        ALL,
        LEGACY,
        COACHING
    }
}
