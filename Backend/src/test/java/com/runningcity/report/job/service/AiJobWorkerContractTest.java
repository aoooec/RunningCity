package com.runningcity.report.job.service;

import com.runningcity.report.job.config.AiRecoveryProperties;
import com.runningcity.report.job.port.AiModelFailure;
import com.runningcity.report.job.port.AiModelPort;
import com.runningcity.report.job.port.AiModelRequest;
import com.runningcity.report.job.port.AiModelResult;
import com.runningcity.report.job.repository.AiGenerationJobClaimRepository;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiJobWorkerContractTest {
    @Test
    void databaseContractBoundsRetryAndRecoversExpiredLease() {
        String url = System.getenv("AI_RECOVERY_DB_URL");
        Assumptions.assumeTrue(url != null, "run through tools/ai_recovery_db_contract.py");
        JdbcClient jdbc = JdbcClient.create(new DriverManagerDataSource(
                url,
                System.getenv("AI_RECOVERY_DB_USER"),
                System.getenv("AI_RECOVERY_DB_PASSWORD")
        ));
        closeOtherRunnableFixtures(jdbc);
        long userId = insertUser(jdbc);
        MutableClock clock = new MutableClock(Instant.parse("2026-08-31T00:00:00Z"));
        AiRecoveryProperties properties = properties();
        AiGenerationJobClaimRepository claims =
                new AiGenerationJobClaimRepository(jdbc);
        AiJobAttemptService attempts = new AiJobAttemptService(jdbc);
        AiJobRetryPolicy retry = new AiJobRetryPolicy(properties);
        AiJobRecoveryScheduler recovery = new AiJobRecoveryScheduler(jdbc);

        long retryJob = insertPendingJob(jdbc, userId, "worker-retry", 3);
        ScriptedPort failures = new ScriptedPort(
                new AiModelFailure(AiModelFailure.Kind.SERVER_5XX),
                new AiModelFailure(AiModelFailure.Kind.SERVER_5XX),
                new AiModelFailure(AiModelFailure.Kind.SERVER_5XX)
        );
        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            AiJobWorker worker = worker(
                    "retry-worker", claims, attempts, retry, failures,
                    properties, clock, executor
            );
            assertEquals(AiJobWorker.RunOutcome.FAILED_RETRYABLE, worker.runOne());
            assertEquals(0, recovery.releaseDueRetries(clock.instant()));
            clock.advance(Duration.ofSeconds(1));
            assertEquals(1, recovery.releaseDueRetries(clock.instant()));
            assertEquals(AiJobWorker.RunOutcome.FAILED_RETRYABLE, worker.runOne());
            clock.advance(Duration.ofSeconds(2));
            assertEquals(1, recovery.releaseDueRetries(clock.instant()));
            assertEquals(AiJobWorker.RunOutcome.FAILED_FINAL, worker.runOne());
            assertEquals(AiJobWorker.RunOutcome.NO_JOB, worker.runOne());
        }
        assertEquals(3, failures.calls);
        assertEquals("FAILED_FINAL", jobString(jdbc, retryJob, "state"));
        assertEquals(
                "RETRY_EXHAUSTED_PROVIDER_5XX",
                jobString(jdbc, retryJob, "last_error_code")
        );
        assertEquals(3L, providerCalls(jdbc, retryJob));

        long blankJob = insertPendingJob(jdbc, userId, "worker-blank", 3);
        ScriptedPort blank = new ScriptedPort(new AiModelResult("fake-v1", " "));
        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            assertEquals(
                    AiJobWorker.RunOutcome.FAILED_FINAL,
                    worker("blank-worker", claims, attempts, retry, blank,
                            properties, clock, executor).runOne()
            );
        }
        assertEquals("BLANK_RESPONSE", jobString(jdbc, blankJob, "last_error_code"));
        assertEquals(1, blank.calls);

        long timeoutJob = insertPendingJob(jdbc, userId, "worker-timeout", 3);
        ScriptedPort stalled = new ScriptedPort(Stall.INSTANCE);
        long started = System.nanoTime();
        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            assertEquals(
                    AiJobWorker.RunOutcome.FAILED_RETRYABLE,
                    worker("timeout-worker", claims, attempts, retry, stalled,
                            properties, clock, executor).runOne()
            );
        }
        assertTrue(Duration.ofNanos(System.nanoTime() - started).toMillis() < 1_000);
        assertEquals("PROVIDER_TIMEOUT", jobString(jdbc, timeoutJob, "last_error_code"));

        long leaseJob = insertPendingJob(jdbc, userId, "worker-lease", 3);
        var staleClaim = claims.claimNext(
                "dead-worker", clock.instant(), clock.instant().plusSeconds(2)
        ).orElseThrow();
        attempts.markProviderCallStarted(staleClaim, "dead-worker", clock.instant());
        clock.advance(Duration.ofSeconds(1));
        assertEquals(0, recovery.recoverExpiredLeases(clock.instant()));
        assertTrue(claims.claimNext(
                "second-worker", clock.instant(), clock.instant().plusSeconds(2)
        ).isEmpty());
        assertEquals(1L, providerCalls(jdbc, leaseJob));
        clock.advance(Duration.ofSeconds(2));
        AiJobRetryPolicy.Decision staleDecision = retry.classify(
                com.runningcity.report.job.domain.AiJobErrorCode.PROVIDER_5XX,
                1, 3, clock.instant()
        );
        assertThrows(
                ConcurrencyFailureException.class,
                () -> attempts.completeFailure(
                        staleClaim, "dead-worker", staleDecision, clock.instant()
                )
        );
        assertEquals("PROCESSING", jobString(jdbc, leaseJob, "state"));
        assertEquals("NOT_FINISHED", attemptOutcome(jdbc, leaseJob, 1));
        assertEquals(1, recovery.recoverExpiredLeases(clock.instant()));
        assertEquals("PENDING", jobString(jdbc, leaseJob, "state"));
        assertEquals("LEASE_EXPIRED", attemptOutcome(jdbc, leaseJob, 1));
        closeJob(jdbc, leaseJob);

        long successJob = insertPendingJob(jdbc, userId, "worker-success", 3);
        ScriptedPort success = new ScriptedPort(
                new AiModelResult("fake-v1", "정상 합성 결과")
        );
        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            AiJobWorker worker = worker(
                    "success-worker", claims, attempts, retry, success,
                    properties, clock, executor
            );
            assertEquals(AiJobWorker.RunOutcome.SUCCEEDED, worker.runOne());
            assertEquals(AiJobWorker.RunOutcome.NO_JOB, worker.runOne());
        }
        assertEquals("SUCCEEDED", jobString(jdbc, successJob, "state"));
        assertEquals("SUCCEEDED", attemptOutcome(jdbc, successJob, 1));
        assertEquals(1L, reportCount(jdbc, successJob));
        assertEquals(1, success.calls);

        long conflictJob = insertPendingJob(jdbc, userId, "worker-conflict", 3);
        long conflictSession = sessionId(jdbc, conflictJob);
        jdbc.sql("""
                INSERT INTO run_ai_report (session_id, content, model)
                VALUES (:sessionId, 'existing', 'legacy')
                """).param("sessionId", conflictSession).update();
        ScriptedPort conflict = new ScriptedPort(
                new AiModelResult("fake-v1", "새 결과")
        );
        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            assertEquals(
                    AiJobWorker.RunOutcome.FAILED_FINAL,
                    worker("conflict-worker", claims, attempts, retry, conflict,
                            properties, clock, executor).runOne()
            );
        }
        assertEquals(
                "REPORT_ALREADY_EXISTS",
                jobString(jdbc, conflictJob, "last_error_code")
        );
        assertEquals("existing", reportContent(jdbc, conflictJob));
        assertEquals(1L, reportCount(jdbc, conflictJob));

        long staleSuccessJob = insertPendingJob(
                jdbc, userId, "worker-stale-success", 3
        );
        var staleSuccessClaim = claims.claimNext(
                "stale-success", clock.instant(), clock.instant().plusSeconds(2)
        ).orElseThrow();
        attempts.markProviderCallStarted(
                staleSuccessClaim, "stale-success", clock.instant()
        );
        clock.advance(Duration.ofSeconds(3));
        assertThrows(
                ConcurrencyFailureException.class,
                () -> attempts.completeSuccess(
                        staleSuccessClaim,
                        "stale-success",
                        new AiModelResult("fake-v1", "late"),
                        clock.instant()
                )
        );
        assertEquals(0L, reportCount(jdbc, staleSuccessJob));
        assertEquals("NOT_FINISHED", attemptOutcome(jdbc, staleSuccessJob, 1));
        assertEquals(1, recovery.recoverExpiredLeases(clock.instant()));
        closeJob(jdbc, staleSuccessJob);

        long rollbackJob = insertPendingJob(jdbc, userId, "worker-rollback", 3);
        ScriptedPort invalidModel = new ScriptedPort(
                new AiModelResult("x".repeat(51), "result")
        );
        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            assertThrows(
                    DataIntegrityViolationException.class,
                    () -> worker(
                            "rollback-worker", claims, attempts, retry, invalidModel,
                            properties, clock, executor
                    ).runOne()
            );
        }
        assertEquals("PROCESSING", jobString(jdbc, rollbackJob, "state"));
        assertEquals("NOT_FINISHED", attemptOutcome(jdbc, rollbackJob, 1));
        assertEquals(0L, reportCount(jdbc, rollbackJob));
    }

    private AiJobWorker worker(
            String workerId,
            AiGenerationJobClaimRepository claims,
            AiJobAttemptService attempts,
            AiJobRetryPolicy retry,
            AiModelPort port,
            AiRecoveryProperties properties,
            Clock clock,
            ExecutorService executor
    ) {
        return new AiJobWorker(
                workerId, claims, attempts, retry, port, properties, clock, executor
        );
    }

    private AiRecoveryProperties properties() {
        AiRecoveryProperties properties = new AiRecoveryProperties();
        properties.setMaxAttempts(3);
        properties.setProviderTimeout(Duration.ofMillis(250));
        properties.setLeaseDuration(Duration.ofSeconds(2));
        properties.setBackoff(List.of(Duration.ofSeconds(1), Duration.ofSeconds(2)));
        return properties;
    }

    private void closeOtherRunnableFixtures(JdbcClient jdbc) {
        jdbc.sql("""
                UPDATE ai_generation_job
                SET state = 'FAILED_FINAL', last_error_code = 'INPUT_INVALID',
                    completed_at = CURRENT_TIMESTAMP,
                    next_attempt_at = NULL, lease_owner = NULL, lease_expires_at = NULL
                WHERE state IN ('PENDING', 'FAILED_RETRYABLE', 'PROCESSING')
                """).update();
    }

    private long insertUser(JdbcClient jdbc) {
        return jdbc.sql("""
                INSERT INTO users (email) VALUES ('worker@example.invalid')
                RETURNING user_id
                """).query(Long.class).single();
    }

    private long insertPendingJob(
            JdbcClient jdbc,
            long userId,
            String key,
            int maxAttempts
    ) {
        long sessionId = jdbc.sql("""
                INSERT INTO run_session (
                    user_id, client_secret_key, type, device_type,
                    start_time, end_time
                ) VALUES (:userId, :key, 'NORMAL', 'PHONE',
                          CURRENT_TIMESTAMP - INTERVAL '30 minutes', CURRENT_TIMESTAMP)
                RETURNING session_id
                """).param("userId", userId).param("key", key)
                .query(Long.class).single();
        String sha = "%064x".formatted(Integer.toUnsignedLong(key.hashCode()));
        long inputId = jdbc.sql("""
                INSERT INTO ai_generation_input (
                    user_id, session_id, input_kind, schema_version,
                    canonical_payload, canonical_sha256
                ) VALUES (:userId, :sessionId, 'V1_REPORT_COMPAT', 1,
                          CAST(:payload AS jsonb), :sha) RETURNING input_id
                """).param("userId", userId).param("sessionId", sessionId)
                .param("payload", payload()).param("sha", sha)
                .query(Long.class).single();
        return jdbc.sql("""
                INSERT INTO ai_generation_job (
                    user_id, session_id, input_id, job_type, state, max_attempts
                ) VALUES (:userId, :sessionId, :inputId,
                          'RUN_REPORT_COMPAT', 'PENDING', :maxAttempts)
                RETURNING job_id
                """).param("userId", userId).param("sessionId", sessionId)
                .param("inputId", inputId).param("maxAttempts", maxAttempts)
                .query(Long.class).single();
    }

    private String payload() {
        return """
                {"total_distance_m":5000,"duration_s":1800,"avg_pace_s_per_km":360,
                 "avg_heart_rate_bpm":null,"elevation_gain_m":0,"fitness_level":"BEGINNER",
                 "target_distance_km":5,"resting_heart_rate_bpm":null}
                """;
    }

    private String jobString(JdbcClient jdbc, long jobId, String column) {
        return jdbc.sql("SELECT " + column + " FROM ai_generation_job WHERE job_id=:id")
                .param("id", jobId).query(String.class).single();
    }

    private long providerCalls(JdbcClient jdbc, long jobId) {
        return jdbc.sql("""
                SELECT COALESCE(sum(provider_call_count), 0)
                FROM ai_generation_attempt WHERE job_id = :id
                """).param("id", jobId).query(Long.class).single();
    }

    private void closeJob(JdbcClient jdbc, long jobId) {
        jdbc.sql("""
                UPDATE ai_generation_job
                SET state='FAILED_FINAL', last_error_code='INPUT_INVALID',
                    completed_at=CURRENT_TIMESTAMP
                WHERE job_id=:id AND state='PENDING'
                """).param("id", jobId).update();
    }

    private long sessionId(JdbcClient jdbc, long jobId) {
        return jdbc.sql("SELECT session_id FROM ai_generation_job WHERE job_id=:id")
                .param("id", jobId).query(Long.class).single();
    }

    private long reportCount(JdbcClient jdbc, long jobId) {
        return jdbc.sql("""
                SELECT count(*) FROM run_ai_report report
                JOIN ai_generation_job job ON job.session_id = report.session_id
                WHERE job.job_id = :id
                """).param("id", jobId).query(Long.class).single();
    }

    private String reportContent(JdbcClient jdbc, long jobId) {
        return jdbc.sql("""
                SELECT report.content FROM run_ai_report report
                JOIN ai_generation_job job ON job.session_id = report.session_id
                WHERE job.job_id = :id
                """).param("id", jobId).query(String.class).single();
    }

    private String attemptOutcome(JdbcClient jdbc, long jobId, int attemptNo) {
        return jdbc.sql("""
                SELECT COALESCE(outcome, 'NOT_FINISHED') FROM ai_generation_attempt
                WHERE job_id=:id AND attempt_no=:attempt
                """).param("id", jobId).param("attempt", attemptNo)
                .query(String.class).single();
    }

    private static final class ScriptedPort implements AiModelPort {
        private final Queue<Object> outcomes = new ArrayDeque<>();
        private int calls;

        private ScriptedPort(Object... outcomes) {
            this.outcomes.addAll(List.of(outcomes));
        }

        @Override
        public AiModelResult generate(AiModelRequest request, Duration timeout) {
            calls++;
            Object outcome = outcomes.remove();
            if (outcome instanceof AiModelFailure failure) {
                throw failure;
            }
            if (outcome == Stall.INSTANCE) {
                try {
                    Thread.sleep(10_000);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new AiModelFailure(
                            AiModelFailure.Kind.TEMPORARY_INFRASTRUCTURE
                    );
                }
            }
            return (AiModelResult) outcome;
        }
    }

    private enum Stall {
        INSTANCE
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
