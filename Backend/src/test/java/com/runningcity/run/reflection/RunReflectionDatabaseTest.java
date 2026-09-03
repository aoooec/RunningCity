package com.runningcity.run.reflection;

import com.runningcity.global.exception.BaseException;
import com.runningcity.global.response.CommonResponseCode;
import com.runningcity.run.ownership.JdbcOwnedFinalizedRunAccess;
import com.runningcity.run.reflection.domain.ReflectionState;
import com.runningcity.run.reflection.dto.RunReflectionRequest;
import com.runningcity.run.reflection.dto.RunReflectionResponse;
import com.runningcity.run.reflection.exception.RunReflectionResponseCode;
import com.runningcity.run.reflection.repository.JdbcRunReflectionRepository;
import com.runningcity.run.reflection.service.RunReflectionService;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RunReflectionDatabaseTest {
    @Test
    void ownerReadUsesOneBoundaryAndMapsAbsentAndUnavailableStates() {
        Fixture fixture = fixture();
        long owner = fixture.user();
        long stranger = fixture.user();
        try {
            long waiting = fixture.waiting(owner, 600);
            assertEquals(ReflectionState.WAITING, fixture.service.get(owner, waiting).state());

            assertCode(RunReflectionResponseCode.RESOURCE_NOT_FOUND,
                    () -> fixture.service.get(stranger, waiting));
            assertCode(RunReflectionResponseCode.RESOURCE_NOT_FOUND,
                    () -> fixture.service.get(owner, Long.MAX_VALUE));
            assertCode(RunReflectionResponseCode.RESOURCE_NOT_FOUND,
                    () -> fixture.service.get(owner, fixture.incomplete(owner)));
            assertCode(RunReflectionResponseCode.RESOURCE_NOT_FOUND,
                    () -> fixture.service.get(owner, fixture.ineligible(owner)));
            assertCode(RunReflectionResponseCode.STATE_UNAVAILABLE,
                    () -> fixture.service.get(owner, fixture.eligibleWithoutLifecycle(owner)));
        } finally {
            fixture.cleanup(owner, stranger);
        }
    }

    @Test
    void putIsCommandIdempotentNormalizesUnicodeAndAppendsEdits() {
        Fixture fixture = fixture();
        long owner = fixture.user();
        try {
            long session = fixture.waiting(owner, 600);
            UUID firstCommand = UUID.randomUUID();
            String normalized = "😀".repeat(500);
            RunReflectionResponse first = fixture.tx(() -> fixture.service.put(
                    owner,
                    session,
                    firstCommand,
                    new RunReflectionRequest(4, 2, "\u00a0" + normalized + "\u00a0")
            ));
            assertEquals(ReflectionState.SUBMITTED, first.state());
            assertEquals(1, first.latestVersion().version());
            assertEquals(normalized, first.latestVersion().note());

            RunReflectionResponse retry = fixture.tx(() -> fixture.service.put(
                    owner,
                    session,
                    firstCommand,
                    new RunReflectionRequest(4, 2, normalized)
            ));
            assertEquals(1, retry.latestVersion().version());
            assertEquals(1L, fixture.versionCount(session));

            assertCode(RunReflectionResponseCode.COMMAND_CONFLICT, () -> fixture.tx(() ->
                    fixture.service.put(
                            owner,
                            session,
                            firstCommand,
                            new RunReflectionRequest(5, 2, normalized)
                    )));

            Instant terminalAt = first.terminalAt();
            RunReflectionResponse edited = fixture.tx(() -> fixture.service.put(
                    owner,
                    session,
                    UUID.randomUUID(),
                    new RunReflectionRequest(5, 3, "  changed  ")
            ));
            assertEquals(2, edited.latestVersion().version());
            assertEquals("changed", edited.latestVersion().note());
            assertEquals(terminalAt, edited.terminalAt());
            assertEquals(ReflectionState.SUBMITTED, edited.state());

            RunReflectionResponse oldCommandRetry = fixture.tx(() -> fixture.service.put(
                    owner,
                    session,
                    firstCommand,
                    new RunReflectionRequest(4, 2, normalized)
            ));
            assertEquals(2, oldCommandRetry.latestVersion().version());
            assertEquals(2L, fixture.versionCount(session));

            assertCode(CommonResponseCode.INVALID_INPUT_VALUE, () -> fixture.tx(() ->
                    fixture.service.put(
                            owner,
                            session,
                            UUID.randomUUID(),
                            new RunReflectionRequest(5, 3, "😀".repeat(501))
                    )));
        } finally {
            fixture.cleanup(owner);
        }
    }

    @Test
    void childReadsRepeatOwnerFinalizedAndEligiblePredicate() {
        Fixture fixture = fixture();
        long owner = fixture.user();
        long stranger = fixture.user();
        try {
            long session = fixture.waiting(owner, 600);
            UUID command = UUID.randomUUID();
            fixture.tx(() -> fixture.service.put(
                    owner,
                    session,
                    command,
                    new RunReflectionRequest(3, 2, null)
            ));

            assertTrue(fixture.repository.findByCommand(owner, session, command).isPresent());
            assertTrue(fixture.repository.findByCommand(stranger, session, command).isEmpty());
            assertEquals(2, fixture.repository.nextVersion(owner, session).orElseThrow());
            assertTrue(fixture.repository.nextVersion(stranger, session).isEmpty());
        } finally {
            fixture.cleanup(owner, stranger);
        }
    }

    @Test
    void dueSubmitAndSkipPersistTimeoutWithoutReopeningOrFabricatingVersions() {
        Fixture fixture = fixture();
        long owner = fixture.user();
        try {
            long dueSubmit = fixture.waiting(owner, -1);
            RunReflectionResponse late = fixture.tx(() -> fixture.service.put(
                    owner,
                    dueSubmit,
                    UUID.randomUUID(),
                    new RunReflectionRequest(3, 2, "late")
            ));
            assertEquals(ReflectionState.TIMED_OUT, late.state());
            assertEquals(1, late.latestVersion().version());

            long dueSkip = fixture.waiting(owner, -1);
            RunReflectionService.SkipResult skip = fixture.tx(() ->
                    fixture.service.skip(owner, dueSkip));
            assertTrue(skip.conflict());
            assertEquals(ReflectionState.TIMED_OUT, skip.response().state());
            assertEquals(0L, fixture.versionCount(dueSkip));

            long skipped = fixture.waiting(owner, 600);
            RunReflectionService.SkipResult firstSkip = fixture.tx(() ->
                    fixture.service.skip(owner, skipped));
            RunReflectionService.SkipResult repeatedSkip = fixture.tx(() ->
                    fixture.service.skip(owner, skipped));
            assertFalse(firstSkip.conflict());
            assertFalse(repeatedSkip.conflict());
            assertEquals(ReflectionState.SKIPPED_BY_USER, repeatedSkip.response().state());
            assertEquals(0L, fixture.versionCount(skipped));

            RunReflectionResponse afterSkip = fixture.tx(() -> fixture.service.put(
                    owner,
                    skipped,
                    UUID.randomUUID(),
                    new RunReflectionRequest(2, 1, "retained for later")
            ));
            assertEquals(ReflectionState.SKIPPED_BY_USER, afterSkip.state());
            assertEquals(1, afterSkip.latestVersion().version());
        } finally {
            fixture.cleanup(owner);
        }
    }

    @Test
    void internalTimeoutIsSingleSessionOnlyAndIdempotent() {
        Fixture fixture = fixture();
        long owner = fixture.user();
        try {
            long due = fixture.waiting(owner, -1);
            assertEquals(
                    RunReflectionService.TimeoutTransition.TIMED_OUT,
                    fixture.tx(() -> fixture.service.transitionTimeoutIfDue(due))
            );
            assertEquals(
                    RunReflectionService.TimeoutTransition.NO_OP,
                    fixture.tx(() -> fixture.service.transitionTimeoutIfDue(due))
            );
            assertEquals(0L, fixture.versionCount(due));
            assertEquals(
                    RunReflectionService.TimeoutTransition.NOT_AVAILABLE,
                    fixture.tx(() -> fixture.service.transitionTimeoutIfDue(Long.MAX_VALUE))
            );
        } finally {
            fixture.cleanup(owner);
        }
    }

    @Test
    void concurrentSubmitAndSkipChooseOneTerminalDecision() throws Exception {
        Fixture fixture = fixture();
        long owner = fixture.user();
        long session = fixture.waiting(owner, 600);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CyclicBarrier start = new CyclicBarrier(2);
        try {
            Future<RunReflectionResponse> submit = executor.submit(() -> fixture.tx(() -> {
                await(start);
                return fixture.service.put(
                        owner,
                        session,
                        UUID.randomUUID(),
                        new RunReflectionRequest(4, 2, null)
                );
            }));
            Future<RunReflectionService.SkipResult> skip = executor.submit(() -> fixture.tx(() -> {
                await(start);
                return fixture.service.skip(owner, session);
            }));

            submit.get(10, TimeUnit.SECONDS);
            RunReflectionService.SkipResult skipResult = skip.get(10, TimeUnit.SECONDS);
            RunReflectionResponse finalState = fixture.service.get(owner, session);
            assertTrue(finalState.state() == ReflectionState.SUBMITTED
                    || finalState.state() == ReflectionState.SKIPPED_BY_USER);
            assertEquals(finalState.state() == ReflectionState.SUBMITTED, skipResult.conflict());
            assertEquals(1L, fixture.versionCount(session));
            assertEquals(1L, fixture.distinctTerminalValueCount(session));
        } finally {
            executor.shutdownNow();
            fixture.cleanup(owner);
        }
    }

    @Test
    void concurrentSubmitAndTimeoutConvergeOnTimedOutWithOneVersion() throws Exception {
        Fixture fixture = fixture();
        long owner = fixture.user();
        long session = fixture.waiting(owner, -1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CyclicBarrier start = new CyclicBarrier(2);
        try {
            Future<RunReflectionResponse> submit = executor.submit(() -> fixture.tx(() -> {
                await(start);
                return fixture.service.put(
                        owner,
                        session,
                        UUID.randomUUID(),
                        new RunReflectionRequest(4, 2, null)
                );
            }));
            Future<RunReflectionService.TimeoutTransition> timeout = executor.submit(() ->
                    fixture.tx(() -> {
                        await(start);
                        return fixture.service.transitionTimeoutIfDue(session);
                    }));

            submit.get(10, TimeUnit.SECONDS);
            timeout.get(10, TimeUnit.SECONDS);
            assertEquals(ReflectionState.TIMED_OUT, fixture.service.get(owner, session).state());
            assertEquals(1L, fixture.versionCount(session));
        } finally {
            executor.shutdownNow();
            fixture.cleanup(owner);
        }
    }

    @Test
    void parentLockSerializesConcurrentVersionAllocation() throws Exception {
        Fixture fixture = fixture();
        long owner = fixture.user();
        long session = fixture.waiting(owner, 600);
        fixture.tx(() -> fixture.service.put(
                owner, session, UUID.randomUUID(), new RunReflectionRequest(3, 2, null)
        ));
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CyclicBarrier start = new CyclicBarrier(2);
        try {
            Future<?> first = executor.submit(() -> fixture.tx(() -> {
                await(start);
                return fixture.service.put(
                        owner, session, UUID.randomUUID(), new RunReflectionRequest(4, 2, "a")
                );
            }));
            Future<?> second = executor.submit(() -> fixture.tx(() -> {
                await(start);
                return fixture.service.put(
                        owner, session, UUID.randomUUID(), new RunReflectionRequest(5, 3, "b")
                );
            }));
            first.get(10, TimeUnit.SECONDS);
            second.get(10, TimeUnit.SECONDS);
            assertEquals(List.of(1, 2, 3), fixture.versions(session));
        } finally {
            executor.shutdownNow();
            fixture.cleanup(owner);
        }
    }

    @Test
    void decisionUsesPostLockClockInsteadOfStaleTransactionStart() throws Exception {
        Fixture fixture = fixture();
        long owner = fixture.user();
        long session = fixture.waiting(owner, 3);
        Instant deadline = fixture.deadline(session);
        java.util.concurrent.CountDownLatch parentLocked = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch competitorStarted = new java.util.concurrent.CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        AtomicReference<Instant> transactionStart = new AtomicReference<>();
        try {
            Future<?> holder = executor.submit(() -> fixture.tx(() -> {
                fixture.jdbc.sql("""
                        SELECT session_id FROM run_session
                        WHERE session_id = :sessionId FOR UPDATE
                        """).param("sessionId", session).query(Long.class).single();
                parentLocked.countDown();
                await(competitorStarted);
                fixture.jdbc.sql("""
                        SELECT pg_sleep(GREATEST(
                            EXTRACT(EPOCH FROM (
                                reflection_deadline_at - clock_timestamp()
                            )) + 0.2,
                            0.2
                        ))
                        FROM run_session
                        WHERE session_id = :sessionId
                        """).param("sessionId", session)
                        .query((rs, rowNumber) -> 1)
                        .single();
                return null;
            }));
            Future<RunReflectionResponse> competitor = executor.submit(() -> fixture.tx(() -> {
                await(parentLocked);
                Instant started = fixture.jdbc.sql("SELECT CURRENT_TIMESTAMP")
                        .query(OffsetDateTime.class).single().toInstant();
                transactionStart.set(started);
                competitorStarted.countDown();
                return fixture.service.put(
                        owner,
                        session,
                        UUID.randomUUID(),
                        new RunReflectionRequest(4, 2, "after lock")
                );
            }));

            holder.get(10, TimeUnit.SECONDS);
            RunReflectionResponse response = competitor.get(10, TimeUnit.SECONDS);
            assertTrue(transactionStart.get().isBefore(deadline));
            assertEquals(ReflectionState.TIMED_OUT, response.state());
            assertFalse(response.terminalAt().isBefore(deadline));
            assertEquals(1, response.latestVersion().version());
        } finally {
            competitorStarted.countDown();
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
        DataSourceTransactionManager manager = new DataSourceTransactionManager(dataSource);
        JdbcClient jdbc = JdbcClient.create(dataSource);
        JdbcRunReflectionRepository repository = new JdbcRunReflectionRepository(jdbc);
        return new Fixture(
                jdbc,
                new TransactionTemplate(manager),
                repository,
                new RunReflectionService(
                        new JdbcOwnedFinalizedRunAccess(jdbc),
                        repository
                )
        );
    }

    private static void assertCode(Object expected, Runnable action) {
        BaseException failure = assertThrows(BaseException.class, action::run);
        assertEquals(expected, failure.getResponseCode());
    }

    private static void await(CyclicBarrier barrier) {
        try {
            barrier.await(5, TimeUnit.SECONDS);
        } catch (Exception failure) {
            throw new IllegalStateException("concurrency barrier failed", failure);
        }
    }

    private static void await(java.util.concurrent.CountDownLatch latch) {
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS));
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("concurrency latch interrupted", failure);
        }
    }

    private static final class Fixture {
        private final JdbcClient jdbc;
        private final TransactionTemplate transaction;
        private final JdbcRunReflectionRepository repository;
        private final RunReflectionService service;

        private Fixture(
                JdbcClient jdbc,
                TransactionTemplate transaction,
                JdbcRunReflectionRepository repository,
                RunReflectionService service
        ) {
            this.jdbc = jdbc;
            this.transaction = transaction;
            this.repository = repository;
            this.service = service;
        }

        <T> T tx(Supplier<T> work) {
            return transaction.execute(status -> work.get());
        }

        long user() {
            return jdbc.sql("INSERT INTO users (email) VALUES (:email) RETURNING user_id")
                    .param("email", "reflection-flow-" + UUID.randomUUID() + "@example.invalid")
                    .query(Long.class).single();
        }

        long waiting(long user, int deadlineSecondsFromNow) {
            return jdbc.sql("""
                    WITH decision AS MATERIALIZED (
                        SELECT clock_timestamp() AS decided_at
                    )
                    INSERT INTO run_session (
                        user_id, type, device_type, start_time, end_time,
                        finish_payload_schema_version, finish_payload_sha256,
                        reflection_wait_started_at, reflection_deadline_at
                    )
                    SELECT
                        :userId, 'NORMAL', 'PHONE',
                        decision.decided_at - INTERVAL '1 hour', decision.decided_at,
                        1, :sha,
                        decision.decided_at +
                            ((:deadlineSeconds - 1800) || ' seconds')::interval,
                        decision.decided_at +
                            (:deadlineSeconds || ' seconds')::interval
                    FROM decision
                    RETURNING session_id
                    """).param("userId", user)
                    .param("sha", "b".repeat(64))
                    .param("deadlineSeconds", deadlineSecondsFromNow)
                    .query(Long.class).single();
        }

        long eligibleWithoutLifecycle(long user) {
            return session(user, "NORMAL", "PHONE", true, true);
        }

        long incomplete(long user) {
            return session(user, "NORMAL", "PHONE", false, false);
        }

        long ineligible(long user) {
            return session(user, "ENTRY", "PHONE", true, true);
        }

        long session(long user, String type, String device, boolean finalized, boolean fingerprint) {
            return jdbc.sql("""
                    INSERT INTO run_session (
                        user_id, type, device_type, start_time, end_time,
                        finish_payload_schema_version, finish_payload_sha256
                    ) VALUES (
                        :userId, :type, :device, clock_timestamp() - INTERVAL '1 hour',
                        CASE WHEN :finalized THEN clock_timestamp() ELSE NULL END,
                        CASE WHEN :fingerprint THEN 1 ELSE NULL END,
                        CASE WHEN :fingerprint THEN :sha ELSE NULL END
                    ) RETURNING session_id
                    """).param("userId", user)
                    .param("type", type)
                    .param("device", device)
                    .param("finalized", finalized)
                    .param("fingerprint", fingerprint)
                    .param("sha", "c".repeat(64))
                    .query(Long.class).single();
        }

        long versionCount(long session) {
            return jdbc.sql("""
                    SELECT count(*) FROM run_reflection_version
                    WHERE session_id = :sessionId
                    """).param("sessionId", session).query(Long.class).single();
        }

        List<Integer> versions(long session) {
            return jdbc.sql("""
                    SELECT version_no FROM run_reflection_version
                    WHERE session_id = :sessionId ORDER BY version_no
                    """).param("sessionId", session).query(Integer.class).list();
        }

        long distinctTerminalValueCount(long session) {
            return jdbc.sql("""
                    SELECT count(DISTINCT reflection_terminal_reason)
                    FROM run_session WHERE session_id = :sessionId
                    """).param("sessionId", session).query(Long.class).single();
        }

        Instant deadline(long session) {
            return jdbc.sql("""
                    SELECT reflection_deadline_at FROM run_session
                    WHERE session_id = :sessionId
                    """).param("sessionId", session)
                    .query(OffsetDateTime.class).single().toInstant();
        }

        void cleanup(long... users) {
            for (long user : users) {
                jdbc.sql("DELETE FROM run_session WHERE user_id = :userId")
                        .param("userId", user).update();
                jdbc.sql("DELETE FROM users WHERE user_id = :userId")
                        .param("userId", user).update();
            }
        }
    }
}
