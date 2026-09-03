package com.runningcity.run.reflection;

import com.runningcity.run.reflection.repository.JdbcRunReflectionRepository;
import com.runningcity.run.repository.RunNativeRepository;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReflectionWaitBootstrapDatabaseTest {
    @Test
    void delayedBootstrapCopiesPreUpdateFinishTimestampAndRetryDoesNotMoveWindow() {
        Fixture fixture = fixture();
        long owner = fixture.user();
        try {
            long session = fixture.finalizedAt(owner, "NORMAL", "PHONE", 45);
            Instant finishTimestamp = fixture.updatedAt(session);

            assertTrue(fixture.tx(() -> fixture.repository.startWaitFromFinishTimestamp(session)));
            Window first = fixture.window(session);
            assertEquals(finishTimestamp, first.startedAt());
            assertEquals(finishTimestamp.plusSeconds(1800), first.deadlineAt());
            assertTrue(first.updatedAt().isAfter(finishTimestamp));
            assertTrue(first.deadlineAt().isBefore(Instant.now()));

            assertFalse(fixture.tx(() -> fixture.repository.startWaitFromFinishTimestamp(session)));
            assertEquals(first, fixture.window(session));
        } finally {
            fixture.cleanup(owner);
        }
    }

    @Test
    void rolledBackBootstrapLeavesOriginalTimestampForReconciliation() {
        Fixture fixture = fixture();
        long owner = fixture.user();
        try {
            long session = fixture.finalizedAt(owner, "NORMAL", "PHONE", 5);
            Instant finishTimestamp = fixture.updatedAt(session);

            fixture.transaction.executeWithoutResult(status -> {
                assertTrue(fixture.repository.startWaitFromFinishTimestamp(session));
                status.setRollbackOnly();
            });
            assertNull(fixture.window(session).startedAt());
            assertEquals(finishTimestamp, fixture.updatedAt(session));

            assertTrue(fixture.tx(() -> fixture.repository.startWaitFromFinishTimestamp(session)));
            assertEquals(finishTimestamp, fixture.window(session).startedAt());
        } finally {
            fixture.cleanup(owner);
        }
    }

    @Test
    void actualFirstAppliedFinishTimestampBecomesWaitOrigin() {
        Fixture fixture = fixture();
        long owner = fixture.user();
        try {
            long session = fixture.unfinished(owner, "NORMAL", "PHONE");
            RunNativeRepository.FinishPersistenceOutcome outcome = fixture.tx(() ->
                    fixture.nativeRepository.finishUpdateSession(
                            session,
                            owner,
                            Instant.now().minusSeconds(60),
                            Instant.now(),
                            null, null, null, null, null, null, null, null,
                            null, null, null, (short) 1, "d".repeat(64)
                    ));
            assertEquals(RunNativeRepository.FinishPersistenceOutcome.FIRST_APPLIED, outcome);
            Instant persistedFinishTimestamp = fixture.updatedAt(session);

            assertTrue(fixture.tx(() -> fixture.repository.startWaitFromFinishTimestamp(session)));
            assertEquals(persistedFinishTimestamp, fixture.window(session).startedAt());
        } finally {
            fixture.cleanup(owner);
        }
    }

    @Test
    void bootstrapIgnoresIneligibleIncompleteAndLegacySessions() {
        Fixture fixture = fixture();
        long owner = fixture.user();
        try {
            long entry = fixture.finalizedAt(owner, "ENTRY", "PHONE", 0);
            long watch = fixture.finalizedAt(owner, "NORMAL", "WATCH", 0);
            long incomplete = fixture.unfinished(owner, "NORMAL", "PHONE");
            long legacy = fixture.legacyFinalized(owner);

            assertFalse(fixture.tx(() -> fixture.repository.startWaitFromFinishTimestamp(entry)));
            assertFalse(fixture.tx(() -> fixture.repository.startWaitFromFinishTimestamp(watch)));
            assertFalse(fixture.tx(() -> fixture.repository.startWaitFromFinishTimestamp(incomplete)));
            assertFalse(fixture.tx(() -> fixture.repository.startWaitFromFinishTimestamp(legacy)));
        } finally {
            fixture.cleanup(owner);
        }
    }

    @Test
    void lockedParentMakesBootstrapBoundedAndRetryKeepsOriginalWindow() throws Exception {
        Fixture fixture = fixture();
        long owner = fixture.user();
        long session = fixture.finalizedAt(owner, "NORMAL", "PHONE", 12);
        Instant finishTimestamp = fixture.updatedAt(session);
        CountDownLatch parentLocked = new CountDownLatch(1);
        CountDownLatch releaseParent = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<?> holder = executor.submit(() -> fixture.tx(() -> {
                fixture.jdbc.sql("""
                        SELECT session_id
                        FROM run_session
                        WHERE session_id = :sessionId
                        FOR UPDATE
                        """).param("sessionId", session).query(Long.class).single();
                parentLocked.countDown();
                await(releaseParent);
                return null;
            }));
            assertTrue(parentLocked.await(5, TimeUnit.SECONDS));

            Future<Boolean> contended = executor.submit(() -> fixture.tx(() ->
                    fixture.repository.startWaitFromFinishTimestamp(session)));
            assertFalse(contended.get(2, TimeUnit.SECONDS));
            assertNull(fixture.window(session).startedAt());

            releaseParent.countDown();
            holder.get(5, TimeUnit.SECONDS);
            assertTrue(fixture.tx(() -> fixture.repository.startWaitFromFinishTimestamp(session)));
            Window recovered = fixture.window(session);
            assertEquals(finishTimestamp, recovered.startedAt());
            assertEquals(finishTimestamp.plusSeconds(1800), recovered.deadlineAt());
        } finally {
            releaseParent.countDown();
            executor.shutdownNow();
            fixture.cleanup(owner);
        }
    }

    private Fixture fixture() {
        String url = System.getenv("AI_RECOVERY_DB_URL");
        Assumptions.assumeTrue(url != null, "run through tools/ai_recovery_db_contract.py");
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                url,
                System.getenv("AI_RECOVERY_DB_USER"),
                System.getenv("AI_RECOVERY_DB_PASSWORD")
        );
        JdbcClient jdbc = JdbcClient.create(dataSource);
        DataSourceTransactionManager manager = new DataSourceTransactionManager(dataSource);
        return new Fixture(
                jdbc,
                new TransactionTemplate(manager),
                new JdbcRunReflectionRepository(jdbc),
                new RunNativeRepository(new NamedParameterJdbcTemplate(dataSource))
        );
    }

    private record Window(Instant startedAt, Instant deadlineAt, Instant updatedAt) {
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("parent lock was not released");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("parent lock wait interrupted", interrupted);
        }
    }

    private static final class Fixture {
        private final JdbcClient jdbc;
        private final TransactionTemplate transaction;
        private final JdbcRunReflectionRepository repository;
        private final RunNativeRepository nativeRepository;

        private Fixture(
                JdbcClient jdbc,
                TransactionTemplate transaction,
                JdbcRunReflectionRepository repository,
                RunNativeRepository nativeRepository
        ) {
            this.jdbc = jdbc;
            this.transaction = transaction;
            this.repository = repository;
            this.nativeRepository = nativeRepository;
        }

        <T> T tx(java.util.function.Supplier<T> work) {
            return transaction.execute(status -> work.get());
        }

        long user() {
            return jdbc.sql("INSERT INTO users (email) VALUES (:email) RETURNING user_id")
                    .param("email", "reflection-bootstrap-" + UUID.randomUUID() + "@example.invalid")
                    .query(Long.class).single();
        }

        long finalizedAt(long user, String type, String device, int minutesAgo) {
            return jdbc.sql("""
                    INSERT INTO run_session (
                        user_id, type, device_type, start_time, end_time,
                        finish_payload_schema_version, finish_payload_sha256, updated_at
                    ) VALUES (
                        :userId, :type, :device,
                        clock_timestamp() - INTERVAL '1 hour', clock_timestamp(),
                        1, :sha,
                        clock_timestamp() - (:minutesAgo || ' minutes')::interval
                    ) RETURNING session_id
                    """).param("userId", user)
                    .param("type", type)
                    .param("device", device)
                    .param("sha", "e".repeat(64))
                    .param("minutesAgo", minutesAgo)
                    .query(Long.class).single();
        }

        long unfinished(long user, String type, String device) {
            return jdbc.sql("""
                    INSERT INTO run_session (user_id, type, device_type, start_time)
                    VALUES (:userId, :type, :device, clock_timestamp() - INTERVAL '1 minute')
                    RETURNING session_id
                    """).param("userId", user)
                    .param("type", type)
                    .param("device", device)
                    .query(Long.class).single();
        }

        long legacyFinalized(long user) {
            return jdbc.sql("""
                    INSERT INTO run_session (
                        user_id, type, device_type, start_time, end_time
                    ) VALUES (
                        :userId, 'NORMAL', 'PHONE',
                        clock_timestamp() - INTERVAL '1 hour', clock_timestamp()
                    ) RETURNING session_id
                    """).param("userId", user).query(Long.class).single();
        }

        Instant updatedAt(long session) {
            return jdbc.sql("SELECT updated_at FROM run_session WHERE session_id = :sessionId")
                    .param("sessionId", session)
                    .query(OffsetDateTime.class).single().toInstant();
        }

        Window window(long session) {
            return jdbc.sql("""
                    SELECT reflection_wait_started_at, reflection_deadline_at, updated_at
                    FROM run_session WHERE session_id = :sessionId
                    """).param("sessionId", session)
                    .query((rs, row) -> new Window(
                            instant(rs.getObject("reflection_wait_started_at", OffsetDateTime.class)),
                            instant(rs.getObject("reflection_deadline_at", OffsetDateTime.class)),
                            instant(rs.getObject("updated_at", OffsetDateTime.class))
                    )).single();
        }

        void cleanup(long user) {
            jdbc.sql("DELETE FROM run_session WHERE user_id = :userId")
                    .param("userId", user).update();
            jdbc.sql("DELETE FROM users WHERE user_id = :userId")
                    .param("userId", user).update();
        }

        private static Instant instant(OffsetDateTime value) {
            return value == null ? null : value.toInstant();
        }
    }
}
