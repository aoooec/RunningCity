package com.runningcity.report.job.repository;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;

@Repository
public class AiGenerationJobClaimRepository {
    private static final String CLAIM_SQL_PREFIX = """
            WITH candidate AS (
                SELECT job.job_id
                FROM ai_generation_job job
            """;
    private static final String CLAIM_SQL_SUFFIX = """
                WHERE job.state = 'PENDING'
                  AND input_id IS NOT NULL
                  AND (next_attempt_at IS NULL OR next_attempt_at <= :now)
                %s
                ORDER BY COALESCE(job.next_attempt_at, job.created_at), job.job_id
                FOR UPDATE OF job SKIP LOCKED
                LIMIT 1
            ), claimed AS (
                UPDATE ai_generation_job job
                SET state = 'PROCESSING',
                    attempt_count = attempt_count + 1,
                    next_attempt_at = NULL,
                    lease_owner = :workerId,
                    lease_expires_at = :leaseExpiresAt,
                    last_error_code = NULL,
                    updated_at = :now
                FROM candidate
                WHERE job.job_id = candidate.job_id
                RETURNING job.job_id, job.user_id, job.session_id, job.input_id,
                          job.job_type, job.attempt_count, job.max_attempts
            ), inserted_attempt AS (
                INSERT INTO ai_generation_attempt (
                    job_id, input_id, attempt_no, input_schema_version,
                    input_sha256, worker_id, provider_call_count, started_at
                )
                SELECT claimed.job_id, claimed.input_id, claimed.attempt_count,
                       input.schema_version, input.canonical_sha256,
                       :workerId, 0, :now
                FROM claimed
                JOIN ai_generation_input input ON input.input_id = claimed.input_id
                RETURNING attempt_id, job_id, attempt_no
            )
            SELECT claimed.job_id, inserted_attempt.attempt_id,
                   claimed.user_id, claimed.session_id, claimed.input_id, claimed.job_type,
                   inserted_attempt.attempt_no, claimed.max_attempts,
                   input.input_kind, input.schema_version, input.canonical_sha256,
                   input.canonical_payload::text AS canonical_payload
            FROM claimed
            JOIN inserted_attempt ON inserted_attempt.job_id = claimed.job_id
            JOIN ai_generation_input input ON input.input_id = claimed.input_id
            """;

    static final String CLAIM_SQL = claimSql("", "");
    static final String LEGACY_CLAIM_SQL = claimSql(
            "JOIN run_session session ON session.session_id = job.session_id "
                    + "AND session.user_id = job.user_id",
            "AND job.job_type = 'RUN_REPORT_COMPAT' "
                    + "AND session.coaching_generation_lane IS NULL"
    );
    static final String COACHING_CLAIM_SQL = claimSql(
            "JOIN run_session session ON session.session_id = job.session_id "
                    + "AND session.user_id = job.user_id",
            "AND job.job_type = 'RUN_COACHING_V1' "
                    + "AND session.coaching_generation_lane = 'COACHING_V1'"
    );

    private final JdbcClient jdbcClient;

    public AiGenerationJobClaimRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    @Transactional
    public Optional<ClaimedJob> claimNext(
            String workerId,
            Instant now,
            Instant leaseExpiresAt
    ) {
        return claim(CLAIM_SQL, workerId, now, leaseExpiresAt);
    }

    @Transactional
    public Optional<ClaimedJob> claimNextLegacy(
            String workerId,
            Instant now,
            Instant leaseExpiresAt
    ) {
        return claim(LEGACY_CLAIM_SQL, workerId, now, leaseExpiresAt);
    }

    @Transactional
    public Optional<ClaimedJob> claimNextCoaching(
            String workerId,
            Instant now,
            Instant leaseExpiresAt
    ) {
        return claim(COACHING_CLAIM_SQL, workerId, now, leaseExpiresAt);
    }

    private Optional<ClaimedJob> claim(
            String sql,
            String workerId,
            Instant now,
            Instant leaseExpiresAt
    ) {
        if (workerId == null || workerId.isBlank()) {
            throw new IllegalArgumentException("workerId is required");
        }
        if (!leaseExpiresAt.isAfter(now)) {
            throw new IllegalArgumentException("lease must expire after claim time");
        }
        OffsetDateTime databaseNow = now.atOffset(ZoneOffset.UTC);
        OffsetDateTime databaseLeaseExpiry = leaseExpiresAt.atOffset(ZoneOffset.UTC);
        return jdbcClient.sql(sql)
                .param("workerId", workerId)
                .param("now", databaseNow)
                .param("leaseExpiresAt", databaseLeaseExpiry)
                .query(ClaimedJob.class)
                .optional();
    }

    private static String claimSql(String join, String scopePredicate) {
        return CLAIM_SQL_PREFIX + join + "\n" + CLAIM_SQL_SUFFIX.formatted(scopePredicate);
    }

    public record ClaimedJob(
            long jobId,
            long attemptId,
            long userId,
            long sessionId,
            long inputId,
            String jobType,
            int attemptNo,
            int maxAttempts,
            String inputKind,
            int schemaVersion,
            String canonicalSha256,
            String canonicalPayload
    ) {
    }
}
