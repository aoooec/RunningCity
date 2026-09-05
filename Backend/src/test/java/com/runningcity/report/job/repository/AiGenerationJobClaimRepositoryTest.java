package com.runningcity.report.job.repository;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiGenerationJobClaimRepositoryTest {
    @Test
    void claimIsOneAtomicSkipLockedJobAndAttemptStatement() {
        String sql = AiGenerationJobClaimRepository.CLAIM_SQL;

        assertTrue(sql.contains("FOR UPDATE OF job SKIP LOCKED"));
        assertTrue(sql.contains("UPDATE ai_generation_job"));
        assertTrue(sql.contains("state = 'PROCESSING'"));
        assertTrue(sql.contains("attempt_count = attempt_count + 1"));
        assertTrue(sql.contains("INSERT INTO ai_generation_attempt"));
        assertTrue(sql.contains("provider_call_count, started_at"));
        assertTrue(sql.contains("RETURNING attempt_id, job_id, attempt_no"));
        assertTrue(sql.indexOf("UPDATE ai_generation_job")
                < sql.indexOf("INSERT INTO ai_generation_attempt"));
        assertTrue(AiGenerationJobClaimRepository.LEGACY_CLAIM_SQL
                .contains("job.job_type = 'RUN_REPORT_COMPAT'"));
        assertTrue(AiGenerationJobClaimRepository.LEGACY_CLAIM_SQL
                .contains("session.coaching_generation_lane IS NULL"));
        assertTrue(AiGenerationJobClaimRepository.COACHING_CLAIM_SQL
                .contains("job.job_type = 'RUN_COACHING_V1'"));
        assertTrue(AiGenerationJobClaimRepository.COACHING_CLAIM_SQL
                .contains("session.coaching_generation_lane = 'COACHING_V1'"));
    }

    @Test
    void invalidClaimBoundaryFailsBeforeDatabaseAccess() {
        AiGenerationJobClaimRepository repository =
                new AiGenerationJobClaimRepository(null);
        Instant now = Instant.parse("2026-08-31T00:00:00Z");

        assertThrows(
                IllegalArgumentException.class,
                () -> repository.claimNext(" ", now, now.plusSeconds(2))
        );
        assertThrows(
                IllegalArgumentException.class,
                () -> repository.claimNext("worker-1", now, now)
        );
    }

    @Test
    void databaseContractRejectsCrossLinksAndClaimsOnlyOnce() throws Exception {
        String url = System.getenv("AI_RECOVERY_DB_URL");
        Assumptions.assumeTrue(url != null, "run through tools/ai_recovery_db_contract.py");
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                url,
                System.getenv("AI_RECOVERY_DB_USER"),
                System.getenv("AI_RECOVERY_DB_PASSWORD")
        );
        JdbcClient jdbc = JdbcClient.create(dataSource);
        jdbc.sql("""
                UPDATE ai_generation_job
                SET state = 'FAILED_FINAL', last_error_code = 'INPUT_INVALID',
                    completed_at = CURRENT_TIMESTAMP
                WHERE state = 'PENDING'
                """).update();
        long userOne = insertUser(jdbc, "one@example.invalid");
        long userTwo = insertUser(jdbc, "two@example.invalid");
        long sessionOne = insertSession(jdbc, userOne, "one");
        long sessionTwo = insertSession(jdbc, userTwo, "two");
        long inputOne = insertInput(jdbc, userOne, sessionOne, "a".repeat(64));
        long inputTwo = insertInput(jdbc, userTwo, sessionTwo, "b".repeat(64));

        jdbc.sql("""
                INSERT INTO ai_generation_job (
                    user_id, session_id, input_id, job_type, state, max_attempts
                ) VALUES (:userId, :sessionId, NULL, 'RUN_REPORT_COMPAT',
                          'WAITING_FOR_INPUTS', 3)
                """).param("userId", userTwo).param("sessionId", sessionTwo).update();
        assertThrows(DataIntegrityViolationException.class, () -> jdbc.sql("""
                INSERT INTO ai_generation_job (
                    user_id, session_id, input_id, job_type, state, max_attempts
                ) VALUES (:userId, :sessionId, NULL, 'RUN_REPORT_COMPAT', 'PENDING', 3)
                """).param("userId", userOne).param("sessionId", sessionOne).update());
        assertThrows(DataIntegrityViolationException.class, () -> insertJob(
                jdbc, userTwo, sessionOne, inputOne
        ));
        assertThrows(DataIntegrityViolationException.class, () -> insertJob(
                jdbc, userOne, sessionTwo, inputOne
        ));

        long jobOne = insertJob(jdbc, userOne, sessionOne, inputOne);
        assertThrows(DataIntegrityViolationException.class, () -> insertAttempt(
                jdbc, jobOne, inputTwo, 1, "b".repeat(64)
        ));
        assertThrows(DataIntegrityViolationException.class, () -> insertAttempt(
                jdbc, jobOne, inputOne, 2, "a".repeat(64)
        ));

        AiGenerationJobClaimRepository repository =
                new AiGenerationJobClaimRepository(jdbc);
        Instant now = Instant.parse("2026-08-31T00:00:00Z");
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            List<Future<Optional<AiGenerationJobClaimRepository.ClaimedJob>>> futures =
                    List.of(
                            executor.submit(() -> claim(repository, ready, start, "worker-1", now)),
                            executor.submit(() -> claim(repository, ready, start, "worker-2", now))
                    );
            ready.await();
            start.countDown();
            long claims = 0;
            for (Future<Optional<AiGenerationJobClaimRepository.ClaimedJob>> future : futures) {
                if (future.get().isPresent()) {
                    claims++;
                }
            }
            assertEquals(1, claims);
        }
        assertEquals(1L, jdbc.sql(
                "SELECT count(*) FROM ai_generation_attempt WHERE job_id = :jobId"
        ).param("jobId", jobOne).query(Long.class).single());
        assertEquals("PROCESSING", jdbc.sql(
                "SELECT state FROM ai_generation_job WHERE job_id = :jobId"
        ).param("jobId", jobOne).query(String.class).single());
    }

    private Optional<AiGenerationJobClaimRepository.ClaimedJob> claim(
            AiGenerationJobClaimRepository repository,
            CountDownLatch ready,
            CountDownLatch start,
            String worker,
            Instant now
    ) throws InterruptedException {
        ready.countDown();
        start.await();
        return repository.claimNext(worker, now, now.plusSeconds(2));
    }

    private long insertUser(JdbcClient jdbc, String email) {
        return jdbc.sql("INSERT INTO users (email) VALUES (:email) RETURNING user_id")
                .param("email", email).query(Long.class).single();
    }

    private long insertSession(JdbcClient jdbc, long userId, String key) {
        return jdbc.sql("""
                INSERT INTO run_session (user_id, client_secret_key, type, device_type)
                VALUES (:userId, :key, 'NORMAL', 'PHONE') RETURNING session_id
                """).param("userId", userId).param("key", key)
                .query(Long.class).single();
    }

    private long insertInput(JdbcClient jdbc, long userId, long sessionId, String sha) {
        String payload = """
                {"total_distance_m":5000,"duration_s":1800,"avg_pace_s_per_km":360,
                 "avg_heart_rate_bpm":null,"elevation_gain_m":0,"fitness_level":"BEGINNER",
                 "target_distance_km":5,"resting_heart_rate_bpm":null}
                """;
        return jdbc.sql("""
                INSERT INTO ai_generation_input (
                    user_id, session_id, input_kind, schema_version,
                    canonical_payload, canonical_sha256
                ) VALUES (:userId, :sessionId, 'V1_REPORT_COMPAT', 1,
                          CAST(:payload AS jsonb), :sha) RETURNING input_id
                """).param("userId", userId).param("sessionId", sessionId)
                .param("payload", payload).param("sha", sha)
                .query(Long.class).single();
    }

    private long insertJob(JdbcClient jdbc, long userId, long sessionId, long inputId) {
        return jdbc.sql("""
                INSERT INTO ai_generation_job (
                    user_id, session_id, input_id, job_type, state, max_attempts
                ) VALUES (:userId, :sessionId, :inputId,
                          'RUN_REPORT_COMPAT', 'PENDING', 3) RETURNING job_id
                """).param("userId", userId).param("sessionId", sessionId)
                .param("inputId", inputId).query(Long.class).single();
    }

    private void insertAttempt(
            JdbcClient jdbc,
            long jobId,
            long inputId,
            int schemaVersion,
            String sha
    ) {
        jdbc.sql("""
                INSERT INTO ai_generation_attempt (
                    job_id, input_id, attempt_no, input_schema_version,
                    input_sha256, worker_id, started_at
                ) VALUES (:jobId, :inputId, 1, :version, :sha, 'cross-link', CURRENT_TIMESTAMP)
                """).param("jobId", jobId).param("inputId", inputId)
                .param("version", schemaVersion).param("sha", sha).update();
    }
}
