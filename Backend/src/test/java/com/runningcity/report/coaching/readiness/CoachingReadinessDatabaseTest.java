package com.runningcity.report.coaching.readiness;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoachingReadinessDatabaseTest {

    @Test
    void submittedPinsExactVersionOneAndLateVersionCannotChangeSourceSet() {
        try (Fixture fixture = fixture()) {
            long owner = fixture.user();
            Source source = fixture.source(owner, "SUBMITTED", "AVAILABLE");

            CoachingReadinessSourceSet first = fixture.activator
                    .activateIfReady(source.sessionId())
                    .orElseThrow();
            fixture.lateReflection(source.sessionId(), 2);
            CoachingReadinessSourceSet retry = fixture.activator
                    .activateIfReady(source.sessionId())
                    .orElseThrow();

            assertEquals(first, retry);
            assertEquals(1, first.terminalReflectionVersionNo());
            assertEquals(source.terminalAt(), first.terminalReflectionUpdatedAt());
            assertEquals(1L, fixture.sourceSetCount(source.sessionId()));
            fixture.assertNoCoachingExecutionRows(source.sessionId());
        }
    }

    @Test
    void everyDistanceOutcomeIsTerminalAndSkipOrTimeoutHasNoReflectionReference() {
        try (Fixture fixture = fixture()) {
            long owner = fixture.user();
            Source available = fixture.source(owner, "SKIPPED_BY_USER", "AVAILABLE");
            Source missing = fixture.source(owner, "SKIPPED_BY_USER", "MISSING");
            Source invalid = fixture.source(owner, "TIMED_OUT", "INVALID");

            List<CoachingReadinessSourceSet> sets = List.of(
                    fixture.activator.activateIfReady(available.sessionId()).orElseThrow(),
                    fixture.activator.activateIfReady(missing.sessionId()).orElseThrow(),
                    fixture.activator.activateIfReady(invalid.sessionId()).orElseThrow()
            );

            assertEquals(3, sets.size());
            sets.forEach(set -> {
                assertNull(set.terminalReflectionVersionNo());
                assertNull(set.terminalReflectionUpdatedAt());
                fixture.assertNoCoachingExecutionRows(set.sessionId());
            });
        }
    }

    @Test
    void compositeConstraintsRejectMismatchedSourceIdentitiesAndTerminalReferences() {
        try (Fixture fixture = fixture()) {
            long firstOwner = fixture.user();
            long secondOwner = fixture.user();
            Source submitted = fixture.source(firstOwner, "SUBMITTED", "AVAILABLE");
            Source other = fixture.source(secondOwner, "SKIPPED_BY_USER", "AVAILABLE");
            Source skipped = fixture.source(firstOwner, "SKIPPED_BY_USER", "AVAILABLE");

            assertThrows(DataAccessException.class, () -> fixture.insertRaw(
                    submitted.withOwner(secondOwner)
            ));
            assertThrows(DataAccessException.class, () -> fixture.insertRaw(
                    submitted.withSnapshot(other.snapshotId())
            ));
            assertThrows(DataAccessException.class, () -> fixture.insertRaw(
                    submitted.withReflection(2, submitted.terminalAt())
            ));
            assertThrows(DataAccessException.class, () -> fixture.insertRaw(
                    submitted.withReflection(
                            1,
                            submitted.terminalAt().plusSeconds(1)
                    )
            ));
            assertThrows(DataAccessException.class, () -> fixture.insertRaw(
                    skipped.withReflection(1, skipped.terminalAt())
            ));
        }
    }

    @Test
    void activationAndSourceSetAreImmutableAndDeferredReferencesPreserveRetentionCascade() {
        try (Fixture fixture = fixture()) {
            long owner = fixture.user();
            Source source = fixture.source(owner, "SUBMITTED", "AVAILABLE");
            CoachingReadinessSourceSet set = fixture.activator
                    .activateIfReady(source.sessionId())
                    .orElseThrow();

            assertThrows(DataAccessException.class, fixture::mutateActivation);
            assertThrows(DataAccessException.class, () -> fixture.mutateSourceSet(set.sourceSetId()));
            assertThrows(RuntimeException.class, () -> fixture.deleteSnapshot(source.snapshotId()));
            assertThrows(RuntimeException.class, () -> fixture.deleteReflection(source.sessionId(), 1));

            fixture.deleteSession(source.sessionId());
            assertEquals(0L, fixture.sourceSetCount(source.sessionId()));
            assertEquals(0L, fixture.snapshotCount(source.snapshotId()));
            assertEquals(0L, fixture.reflectionCount(source.sessionId()));
        }
    }

    @Test
    void reconcilerBootstrapsThenTimesOutThenActivatesOneMutationPerInvocation() {
        try (Fixture fixture = fixture()) {
            long owner = fixture.user();
            long session = fixture.finishedWithoutReflectionWindow(owner);

            assertEquals(
                    CoachingReadinessReconciler.ReconciliationOutcome.REFLECTION_WAIT_STARTED,
                    fixture.reconciler.reconcileOne()
            );
            assertEquals(0L, fixture.sourceSetCount(session));

            long dueSession = fixture.dueWaitingSession(owner);
            assertEquals(dueSession, fixture.transitionNextDueReflection().orElseThrow());
            assertEquals(0L, fixture.sourceSetCount(dueSession));
            fixture.activator.activateIfReady(dueSession).orElseThrow();
            assertEquals(1L, fixture.sourceSetCount(dueSession));
            fixture.restoreActivation();
            assertEquals(
                    CoachingReadinessReconciler.ReconciliationOutcome.NO_CANDIDATE,
                    fixture.reconciler.reconcileOne()
            );
        }
    }

    @Test
    void concurrentDirectAndScannedActivationConvergeOnOneSourceSet() throws Exception {
        try (Fixture fixture = fixture();
             ExecutorService executor = Executors.newFixedThreadPool(2)) {
            long owner = fixture.user();
            Source source = fixture.source(owner, "SKIPPED_BY_USER", "AVAILABLE");
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);

            Future<?> direct = executor.submit(() -> {
                ready.countDown();
                fixture.await(start);
                fixture.activator.activateIfReady(source.sessionId());
            });
            Future<?> scanned = executor.submit(() -> {
                ready.countDown();
                fixture.await(start);
                fixture.reconciler.reconcileOne();
            });
            assertTrue(ready.await(2, TimeUnit.SECONDS));
            start.countDown();
            direct.get(5, TimeUnit.SECONDS);
            scanned.get(5, TimeUnit.SECONDS);

            assertEquals(1L, fixture.sourceSetCount(source.sessionId()));
        }
    }

    @Test
    void failedInsertRollsBackAndNextScanRediscoversTheSource() {
        try (Fixture fixture = fixture()) {
            long owner = fixture.user();
            Source source = fixture.sourceAtActivation(
                    owner, "SKIPPED_BY_USER", "MISSING"
            );
            fixture.installFailingSourceSetInsert();

            try {
                assertThrows(DataAccessException.class, fixture.reconciler::reconcileOne);
            } finally {
                fixture.removeFailingSourceSetInsert();
            }

            assertEquals(0L, fixture.sourceSetCount(source.sessionId()));
            assertEquals(
                    CoachingReadinessReconciler.ReconciliationOutcome.SOURCE_SET_ACTIVATED,
                    fixture.reconciler.reconcileOne()
            );
            assertEquals(1L, fixture.sourceSetCount(source.sessionId()));
        }
    }

    @Test
    void lockedOnlyCandidateIsBoundedNoOpAndLaterScanRecovers() throws Exception {
        try (Fixture fixture = fixture();
             ExecutorService executor = Executors.newFixedThreadPool(2)) {
            long owner = fixture.user();
            Source source = fixture.source(owner, "SKIPPED_BY_USER", "INVALID");
            CountDownLatch locked = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            Future<?> holder = executor.submit(() -> fixture.holdSessionLock(
                    source.sessionId(), locked, release
            ));
            assertTrue(locked.await(2, TimeUnit.SECONDS));

            Future<CoachingReadinessReconciler.ReconciliationOutcome> contender =
                    executor.submit(fixture.reconciler::reconcileOne);
            CoachingReadinessReconciler.ReconciliationOutcome whileLocked;
            try {
                whileLocked = contender.get(2, TimeUnit.SECONDS);
            } finally {
                release.countDown();
                holder.get(5, TimeUnit.SECONDS);
            }

            assertEquals(
                    CoachingReadinessReconciler.ReconciliationOutcome.NO_CANDIDATE,
                    whileLocked
            );
            assertEquals(
                    CoachingReadinessReconciler.ReconciliationOutcome.SOURCE_SET_ACTIVATED,
                    fixture.reconciler.reconcileOne()
            );
            assertEquals(1L, fixture.sourceSetCount(source.sessionId()));
        }
    }

    @Test
    void ownerReadyIndexProvidesStableFutureOrderingAndNoMutableLaneExists() {
        try (Fixture fixture = fixture()) {
            long owner = fixture.user();
            Source first = fixture.source(owner, "SKIPPED_BY_USER", "AVAILABLE");
            Source second = fixture.source(owner, "SKIPPED_BY_USER", "AVAILABLE");
            fixture.activator.activateIfReady(first.sessionId()).orElseThrow();
            fixture.activator.activateIfReady(second.sessionId()).orElseThrow();

            assertTrue(fixture.ownerReadyIndexIsExact());
            assertEquals(first.sessionId(), fixture.firstForOwner(owner).sessionId());
            assertFalse(fixture.tableExists("coaching_generation_lane"));
            assertFalse(fixture.tableExists("coaching_generation_job"));
        }
    }

    @Test
    void preActivationTerminalSourceIsNotActivatedOrBootstrapped() {
        try (Fixture fixture = fixture()) {
            long owner = fixture.user();
            Source source = fixture.preActivationSource(owner);

            assertTrue(fixture.activator.activateIfReady(source.sessionId()).isEmpty());
            assertEquals(
                    CoachingReadinessReconciler.ReconciliationOutcome.NO_CANDIDATE,
                    fixture.reconciler.reconcileOne()
            );
            assertEquals(0L, fixture.sourceSetCount(source.sessionId()));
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
        return new Fixture(dataSource);
    }

    @Configuration
    @EnableTransactionManagement(proxyTargetClass = true)
    static class TransactionConfiguration {
    }

    private static final class Fixture implements AutoCloseable {
        private final AnnotationConfigApplicationContext context;
        private final JdbcClient jdbc;
        private final PlatformTransactionManager transactionManager;
        private final TransactionTemplate transaction;
        private final List<Long> userIds = new ArrayList<>();
        private final CoachingReadinessActivator activator;
        private final CoachingReadinessReconciler reconciler;
        private final CoachingReadinessRepository repository;
        private Instant originalActivation;

        private Fixture(DriverManagerDataSource dataSource) {
            context = new AnnotationConfigApplicationContext();
            context.register(TransactionConfiguration.class);
            context.registerBean(DataSource.class, () -> dataSource);
            context.registerBean(
                    PlatformTransactionManager.class,
                    () -> new DataSourceTransactionManager(dataSource)
            );
            context.registerBean(JdbcClient.class, () -> JdbcClient.create(dataSource));
            context.registerBean(CoachingReadinessRepository.class);
            context.registerBean(CoachingReadinessActivator.class);
            context.registerBean(CoachingReadinessReconciler.class);
            context.refresh();
            jdbc = context.getBean(JdbcClient.class);
            transactionManager = context.getBean(PlatformTransactionManager.class);
            transaction = new TransactionTemplate(transactionManager);
            repository = context.getBean(CoachingReadinessRepository.class);
            activator = context.getBean(CoachingReadinessActivator.class);
            reconciler = context.getBean(CoachingReadinessReconciler.class);
        }

        private long user() {
            long id = jdbc.sql("INSERT INTO users (email) VALUES (:email) RETURNING user_id")
                    .param("email", "coaching-readiness-" + UUID.randomUUID() + "@example.invalid")
                    .query(Long.class)
                    .single();
            userIds.add(id);
            return id;
        }

        private Source source(long owner, String terminalReason, String status) {
            Instant waitStarted = Instant.now().plusSeconds(1);
            return source(owner, terminalReason, status, waitStarted);
        }

        private Source sourceAtActivation(
                long owner,
                String terminalReason,
                String status
        ) {
            return source(
                    owner,
                    terminalReason,
                    status,
                    activation().plusMillis(1)
            );
        }

        private Source source(
                long owner,
                String terminalReason,
                String status,
                Instant waitStarted
        ) {
            Instant deadline = waitStarted.plusSeconds(1800);
            Instant terminalAt = "TIMED_OUT".equals(terminalReason)
                    ? deadline.plusSeconds(1)
                    : waitStarted.plusSeconds(1);
            long session = jdbc.sql("""
                    INSERT INTO run_session (
                        user_id, type, device_type, start_time, end_time,
                        finish_payload_schema_version, finish_payload_sha256,
                        reflection_wait_started_at, reflection_deadline_at,
                        reflection_terminal_reason, reflection_terminal_at
                    ) VALUES (
                        :owner, 'NORMAL', 'PHONE',
                        :startTime, :endTime, 1, :sha,
                        :waitStarted, :deadline, :terminalReason, :terminalAt
                    ) RETURNING session_id
                    """)
                    .param("owner", owner)
                    .param("startTime", offset(waitStarted.minusSeconds(3600)))
                    .param("endTime", offset(waitStarted))
                    .param("sha", digestFor(owner, userIds.size()))
                    .param("waitStarted", offset(waitStarted))
                    .param("deadline", offset(deadline))
                    .param("terminalReason", terminalReason)
                    .param("terminalAt", offset(terminalAt))
                    .query(Long.class)
                    .single();
            if ("SUBMITTED".equals(terminalReason)) {
                reflection(session, 1, terminalAt);
            }
            long snapshot = distanceSnapshot(owner, session, status);
            return new Source(owner, session, snapshot, terminalReason, terminalAt);
        }

        private Source preActivationSource(long owner) {
            Instant waitStarted = activation().minusSeconds(60);
            Instant terminalAt = waitStarted.plusSeconds(1);
            long session = jdbc.sql("""
                    INSERT INTO run_session (
                        user_id, type, device_type, start_time, end_time,
                        finish_payload_schema_version, finish_payload_sha256,
                        reflection_wait_started_at, reflection_deadline_at,
                        reflection_terminal_reason, reflection_terminal_at
                    ) VALUES (
                        :owner, 'NORMAL', 'PHONE', :startTime, :endTime,
                        1, :sha, :waitStarted, :deadline,
                        'SKIPPED_BY_USER', :terminalAt
                    ) RETURNING session_id
                    """)
                    .param("owner", owner)
                    .param("startTime", offset(waitStarted.minusSeconds(3600)))
                    .param("endTime", offset(waitStarted))
                    .param("sha", digestFor(owner, 93))
                    .param("waitStarted", offset(waitStarted))
                    .param("deadline", offset(waitStarted.plusSeconds(1800)))
                    .param("terminalAt", offset(terminalAt))
                    .query(Long.class)
                    .single();
            long snapshot = distanceSnapshot(owner, session, "AVAILABLE");
            return new Source(owner, session, snapshot, "SKIPPED_BY_USER", terminalAt);
        }

        private long finishedWithoutReflectionWindow(long owner) {
            Instant now = Instant.now();
            long session = jdbc.sql("""
                    INSERT INTO run_session (
                        user_id, type, device_type, start_time, end_time,
                        finish_payload_schema_version, finish_payload_sha256, updated_at
                    ) VALUES (
                        :owner, 'NORMAL', 'PHONE', :startTime, :endTime,
                        1, :sha, clock_timestamp()
                    ) RETURNING session_id
                    """)
                    .param("owner", owner)
                    .param("startTime", offset(now.minusSeconds(60)))
                    .param("endTime", offset(now))
                    .param("sha", digestFor(owner, 91))
                    .query(Long.class)
                    .single();
            distanceSnapshot(owner, session, "AVAILABLE");
            return session;
        }

        private long dueWaitingSession(long owner) {
            originalActivation = activation();
            setActivation(originalActivation.minusSeconds(7200));
            Instant waitStarted = Instant.now().minusSeconds(1860);
            long session = jdbc.sql("""
                    INSERT INTO run_session (
                        user_id, type, device_type, start_time, end_time,
                        finish_payload_schema_version, finish_payload_sha256,
                        reflection_wait_started_at, reflection_deadline_at
                    ) VALUES (
                        :owner, 'NORMAL', 'PHONE', :startTime, :endTime,
                        1, :sha, :waitStarted, :deadline
                    ) RETURNING session_id
                    """)
                    .param("owner", owner)
                    .param("startTime", offset(waitStarted.minusSeconds(3600)))
                    .param("endTime", offset(waitStarted))
                    .param("sha", digestFor(owner, 92))
                    .param("waitStarted", offset(waitStarted))
                    .param("deadline", offset(waitStarted.plusSeconds(1800)))
                    .query(Long.class)
                    .single();
            distanceSnapshot(owner, session, "AVAILABLE");
            return session;
        }

        private java.util.Optional<Long> transitionNextDueReflection() {
            return repository.transitionNextDueReflection();
        }

        private long distanceSnapshot(long owner, long session, String status) {
            String reason = switch (status) {
                case "AVAILABLE" -> "NONE";
                case "MISSING" -> "SOURCE_MISSING";
                case "INVALID" -> "NEGATIVE";
                default -> throw new IllegalArgumentException(status);
            };
            Long metres = "AVAILABLE".equals(status) ? 1000L : null;
            return jdbc.sql("""
                    INSERT INTO run_distance_analysis_snapshot (
                        source_session_id, owner_user_id, source_run_type,
                        source_device_type, source_finish_schema_version,
                        source_finish_sha256, snapshot_contract_version,
                        source, unit, status, reason, canonical_metres
                    )
                    SELECT session_id, user_id, type, device_type,
                           finish_payload_schema_version, finish_payload_sha256,
                           'RCV2-DISTANCE-SNAPSHOT-001', 'ROUTE_DERIVED', 'METRES',
                           :status, :reason, :metres
                    FROM run_session
                    WHERE session_id = :session AND user_id = :owner
                    RETURNING analysis_snapshot_id
                    """)
                    .param("status", status)
                    .param("reason", reason)
                    .param("metres", metres)
                    .param("session", session)
                    .param("owner", owner)
                    .query(Long.class)
                    .single();
        }

        private void reflection(long session, int version, Instant updatedAt) {
            jdbc.sql("""
                    INSERT INTO run_reflection_version (
                        session_id, version_no, command_id,
                        perceived_effort, satisfaction, note, updated_at
                    ) VALUES (
                        :session, :version, :command, 3, 2, NULL, :updatedAt
                    )
                    """)
                    .param("session", session)
                    .param("version", version)
                    .param("command", UUID.randomUUID())
                    .param("updatedAt", offset(updatedAt))
                    .update();
        }

        private void lateReflection(long session, int version) {
            reflection(session, version, Instant.now().plusSeconds(version + 5L));
        }

        private void insertRaw(Source source) {
            jdbc.sql("""
                    INSERT INTO coaching_generation_source_set (
                        owner_user_id, session_id,
                        source_finish_schema_version, source_finish_sha256,
                        distance_snapshot_id, distance_snapshot_contract_version,
                        reflection_terminal_reason, reflection_terminal_at,
                        terminal_reflection_version_no,
                        terminal_reflection_updated_at,
                        readiness_contract_version
                    )
                    SELECT
                        :owner, run.session_id,
                        run.finish_payload_schema_version, run.finish_payload_sha256,
                        :snapshot, 'RCV2-DISTANCE-SNAPSHOT-001',
                        :terminalReason, :terminalAt,
                        :reflectionVersion, :reflectionUpdatedAt,
                        'RCV2-COACHING-READINESS-001'
                    FROM run_session run
                    WHERE run.session_id = :session
                    """)
                    .param("owner", source.owner())
                    .param("snapshot", source.snapshotId())
                    .param("terminalReason", source.terminalReason())
                    .param("terminalAt", offset(source.terminalAt()))
                    .param("reflectionVersion", source.reflectionVersion())
                    .param("reflectionUpdatedAt", offset(source.reflectionUpdatedAt()))
                    .param("session", source.sessionId())
                    .update();
        }

        private void mutateActivation() {
            jdbc.sql("""
                    UPDATE coaching_readiness_contract_activation
                    SET activated_at = activated_at + INTERVAL '1 second'
                    """).update();
        }

        private void mutateSourceSet(long sourceSetId) {
            jdbc.sql("""
                    UPDATE coaching_generation_source_set
                    SET ready_at = ready_at + INTERVAL '1 second'
                    WHERE source_set_id = :sourceSetId
                    """).param("sourceSetId", sourceSetId).update();
        }

        private void deleteSnapshot(long snapshotId) {
            transaction.executeWithoutResult(ignored -> jdbc.sql("""
                    DELETE FROM run_distance_analysis_snapshot
                    WHERE analysis_snapshot_id = :snapshotId
                    """).param("snapshotId", snapshotId).update());
        }

        private void deleteReflection(long session, int version) {
            transaction.executeWithoutResult(ignored -> jdbc.sql("""
                    DELETE FROM run_reflection_version
                    WHERE session_id = :session AND version_no = :version
                    """).param("session", session).param("version", version).update());
        }

        private void deleteSession(long session) {
            transaction.executeWithoutResult(ignored -> jdbc.sql("""
                    DELETE FROM run_session WHERE session_id = :session
                    """).param("session", session).update());
        }

        private void installFailingSourceSetInsert() {
            jdbc.sql("""
                    CREATE FUNCTION fail_coaching_source_set_insert()
                    RETURNS trigger LANGUAGE plpgsql AS $$
                    BEGIN
                        RAISE EXCEPTION 'synthetic source set rollback'
                            USING ERRCODE = '40001';
                    END;
                    $$
                    """).update();
            jdbc.sql("""
                    CREATE TRIGGER trg_fail_coaching_source_set_insert
                    BEFORE INSERT ON coaching_generation_source_set
                    FOR EACH ROW EXECUTE FUNCTION fail_coaching_source_set_insert()
                    """).update();
        }

        private void removeFailingSourceSetInsert() {
            jdbc.sql("""
                    DROP TRIGGER IF EXISTS trg_fail_coaching_source_set_insert
                    ON coaching_generation_source_set
                    """).update();
            jdbc.sql("DROP FUNCTION IF EXISTS fail_coaching_source_set_insert()").update();
        }

        private void holdSessionLock(long session, CountDownLatch locked, CountDownLatch release) {
            transaction.executeWithoutResult(ignored -> {
                jdbc.sql("""
                        SELECT session_id FROM run_session
                        WHERE session_id = :session FOR UPDATE
                        """).param("session", session).query(Long.class).single();
                locked.countDown();
                await(release);
            });
        }

        private void await(CountDownLatch latch) {
            try {
                if (!latch.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("test latch timeout");
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("test latch interrupted", interrupted);
            }
        }

        private long sourceSetCount(long session) {
            return jdbc.sql("""
                    SELECT count(*) FROM coaching_generation_source_set
                    WHERE session_id = :session
                    """).param("session", session).query(Long.class).single();
        }

        private long snapshotCount(long snapshot) {
            return jdbc.sql("""
                    SELECT count(*) FROM run_distance_analysis_snapshot
                    WHERE analysis_snapshot_id = :snapshot
                    """).param("snapshot", snapshot).query(Long.class).single();
        }

        private long reflectionCount(long session) {
            return jdbc.sql("""
                    SELECT count(*) FROM run_reflection_version WHERE session_id = :session
                    """).param("session", session).query(Long.class).single();
        }

        private void assertNoCoachingExecutionRows(long session) {
            assertEquals(0L, jdbc.sql("""
                    SELECT count(*) FROM ai_generation_input WHERE session_id = :session
                    """).param("session", session).query(Long.class).single());
            assertEquals(0L, jdbc.sql("""
                    SELECT count(*) FROM ai_generation_job WHERE session_id = :session
                    """).param("session", session).query(Long.class).single());
            assertEquals(0L, jdbc.sql("""
                    SELECT count(*) FROM run_ai_report WHERE session_id = :session
                    """).param("session", session).query(Long.class).single());
        }

        private boolean ownerReadyIndexIsExact() {
            return jdbc.sql("""
                    SELECT indexdef LIKE '%(owner_user_id, ready_at, source_set_id)%'
                    FROM pg_indexes
                    WHERE schemaname = current_schema()
                      AND indexname = 'coaching_source_set_owner_ready_idx'
                    """).query(Boolean.class).single();
        }

        private CoachingReadinessSourceSet firstForOwner(long owner) {
            return repository.findFirstForOwner(owner).orElseThrow();
        }

        private boolean tableExists(String table) {
            return jdbc.sql("SELECT to_regclass(:table) IS NOT NULL")
                    .param("table", table)
                    .query(Boolean.class)
                    .single();
        }

        private Instant activation() {
            return jdbc.sql("""
                    SELECT activated_at FROM coaching_readiness_contract_activation
                    WHERE readiness_contract_version = 'RCV2-COACHING-READINESS-001'
                    """).query(OffsetDateTime.class).single().toInstant();
        }

        private void restoreActivation() {
            if (originalActivation == null) {
                return;
            }
            setActivation(originalActivation);
            originalActivation = null;
        }

        private void setActivation(Instant value) {
            jdbc.sql("ALTER TABLE coaching_readiness_contract_activation DISABLE TRIGGER "
                    + "trg_reject_coaching_readiness_activation_change").update();
            try {
                jdbc.sql("""
                        UPDATE coaching_readiness_contract_activation
                        SET activated_at = :activatedAt
                        WHERE readiness_contract_version = 'RCV2-COACHING-READINESS-001'
                        """).param("activatedAt", offset(value)).update();
            } finally {
                jdbc.sql("ALTER TABLE coaching_readiness_contract_activation ENABLE TRIGGER "
                        + "trg_reject_coaching_readiness_activation_change").update();
            }
        }

        @Override
        public void close() {
            removeFailingSourceSetInsert();
            restoreActivation();
            for (long user : userIds) {
                jdbc.sql("DELETE FROM run_session WHERE user_id = :user")
                        .param("user", user).update();
                jdbc.sql("DELETE FROM users WHERE user_id = :user")
                        .param("user", user).update();
            }
            context.close();
        }

        private static String digestFor(long owner, int salt) {
            String value = Long.toHexString(owner) + Integer.toHexString(salt);
            return (value + "0".repeat(64)).substring(0, 64);
        }

        private static OffsetDateTime offset(Instant value) {
            return value == null ? null : value.atOffset(ZoneOffset.UTC);
        }
    }

    private record Source(
            long owner,
            long sessionId,
            long snapshotId,
            String terminalReason,
            Instant terminalAt,
            Integer reflectionVersion,
            Instant reflectionUpdatedAt
    ) {
        private Source(
                long owner,
                long sessionId,
                long snapshotId,
                String terminalReason,
                Instant terminalAt
        ) {
            this(
                    owner,
                    sessionId,
                    snapshotId,
                    terminalReason,
                    terminalAt,
                    "SUBMITTED".equals(terminalReason) ? 1 : null,
                    "SUBMITTED".equals(terminalReason) ? terminalAt : null
            );
        }

        private Source withOwner(long value) {
            return new Source(
                    value, sessionId, snapshotId, terminalReason, terminalAt,
                    reflectionVersion, reflectionUpdatedAt
            );
        }

        private Source withSnapshot(long value) {
            return new Source(
                    owner, sessionId, value, terminalReason, terminalAt,
                    reflectionVersion, reflectionUpdatedAt
            );
        }

        private Source withReflection(Integer version, Instant updatedAt) {
            return new Source(
                    owner, sessionId, snapshotId, terminalReason, terminalAt,
                    version, updatedAt
            );
        }
    }
}
