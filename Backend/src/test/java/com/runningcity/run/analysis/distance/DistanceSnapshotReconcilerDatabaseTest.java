package com.runningcity.run.analysis.distance;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DistanceSnapshotReconcilerDatabaseTest {

    @Test
    void preActivationTerminalSourceIsNeverAutomaticallyReconciled() {
        try (Fixture fixture = fixture()) {
            long preActivationSession = fixture.preActivationSession();

            assertEquals(
                    DistanceSnapshotReconciler.ReconciliationOutcome.NO_CANDIDATE,
                    fixture.reconciler.reconcileOne()
            );
            assertEquals(0L, fixture.snapshotCount(preActivationSession));
        }
    }

    @Test
    void oneInvocationMaterializesAtMostOneAvailableMissingOrInvalidCandidate() {
        try (Fixture fixture = fixture()) {
            long userId = fixture.insertUser();
            long available = fixture.insertPostActivationSession(userId, 1234.5);
            long missing = fixture.insertPostActivationSession(userId, null);
            long invalid = fixture.insertPostActivationSession(userId, -0.1);

            assertEquals(
                    DistanceSnapshotReconciler.ReconciliationOutcome.MATERIALIZED,
                    fixture.reconciler.reconcileOne()
            );
            assertEquals(1L, fixture.totalSnapshotCount(userId));
            assertEquals(
                    DistanceSnapshotReconciler.ReconciliationOutcome.MATERIALIZED,
                    fixture.reconciler.reconcileOne()
            );
            assertEquals(2L, fixture.totalSnapshotCount(userId));
            assertEquals(
                    DistanceSnapshotReconciler.ReconciliationOutcome.MATERIALIZED,
                    fixture.reconciler.reconcileOne()
            );
            assertEquals(3L, fixture.totalSnapshotCount(userId));
            assertEquals(
                    DistanceSnapshotReconciler.ReconciliationOutcome.NO_CANDIDATE,
                    fixture.reconciler.reconcileOne()
            );

            assertEquals("AVAILABLE:NONE:1235", fixture.outcome(available));
            assertEquals("MISSING:SOURCE_MISSING:", fixture.outcome(missing));
            assertEquals("INVALID:NEGATIVE:", fixture.outcome(invalid));
        }
    }

    @Test
    void existingCurrentContractSnapshotIsExcluded() {
        try (Fixture fixture = fixture()) {
            long userId = fixture.insertUser();
            long sessionId = fixture.insertPostActivationSession(userId, 500.0);

            long directId = fixture.materializer.materialize(sessionId).orElseThrow().snapshotId();

            assertEquals(
                    DistanceSnapshotReconciler.ReconciliationOutcome.NO_CANDIDATE,
                    fixture.reconciler.reconcileOne()
            );
            assertEquals(directId, fixture.snapshotId(sessionId));
            assertEquals(1L, fixture.snapshotCount(sessionId));
        }
    }

    @Test
    void lockedOnlyCandidateIsSkippedAndRemainsRecoverable() throws Exception {
        try (Fixture fixture = fixture();
             ExecutorService executor = Executors.newFixedThreadPool(2)) {
            long userId = fixture.insertUser();
            long sessionId = fixture.insertPostActivationSession(userId, 700.0);
            CountDownLatch locked = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);

            Future<?> holder = executor.submit(() -> fixture.holdSessionLock(
                    sessionId, locked, release
            ));
            assertTrue(locked.await(2, TimeUnit.SECONDS));
            Future<DistanceSnapshotReconciler.ReconciliationOutcome> contender =
                    executor.submit(fixture.reconciler::reconcileOne);

            DistanceSnapshotReconciler.ReconciliationOutcome whileLocked;
            try {
                whileLocked = contender.get(2, TimeUnit.SECONDS);
            } finally {
                release.countDown();
                holder.get(2, TimeUnit.SECONDS);
            }

            assertEquals(
                    DistanceSnapshotReconciler.ReconciliationOutcome.NO_CANDIDATE,
                    whileLocked
            );
            assertEquals(0L, fixture.snapshotCount(sessionId));
            assertEquals(
                    DistanceSnapshotReconciler.ReconciliationOutcome.MATERIALIZED,
                    fixture.reconciler.reconcileOne()
            );
            assertEquals(1L, fixture.snapshotCount(sessionId));
        }
    }

    @Test
    void concurrentReconcilersConvergeOnOnePersistedIdentity() throws Exception {
        try (Fixture fixture = fixture();
             ExecutorService executor = Executors.newFixedThreadPool(2)) {
            long userId = fixture.insertUser();
            long sessionId = fixture.insertPostActivationSession(userId, 800.0);
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);

            Future<DistanceSnapshotReconciler.ReconciliationOutcome> first =
                    executor.submit(() -> fixture.concurrentReconcile(ready, start));
            Future<DistanceSnapshotReconciler.ReconciliationOutcome> second =
                    executor.submit(() -> fixture.concurrentReconcile(ready, start));
            assertTrue(ready.await(2, TimeUnit.SECONDS));
            start.countDown();

            List<DistanceSnapshotReconciler.ReconciliationOutcome> outcomes =
                    List.of(first.get(), second.get());
            assertEquals(1L, outcomes.stream()
                    .filter(value -> value ==
                            DistanceSnapshotReconciler.ReconciliationOutcome.MATERIALIZED)
                    .count());
            assertEquals(1L, outcomes.stream()
                    .filter(value -> value ==
                            DistanceSnapshotReconciler.ReconciliationOutcome.NO_CANDIDATE)
                    .count());
            assertEquals(1L, fixture.snapshotCount(sessionId));
        }
    }

    @Test
    void failedMaterializationRollsBackAndLaterInvocationFindsSourceAgain() {
        try (Fixture fixture = fixture()) {
            long userId = fixture.insertUser();
            long sessionId = fixture.insertPostActivationSession(userId, 900.0);
            fixture.installFailingInsertTrigger();

            try {
                assertThrows(DataAccessException.class, fixture.reconciler::reconcileOne);
            } finally {
                fixture.removeFailingInsertTrigger();
            }

            assertEquals(0L, fixture.snapshotCount(sessionId));
            assertEquals(1L, fixture.sourceCount(sessionId));
            assertEquals(
                    DistanceSnapshotReconciler.ReconciliationOutcome.MATERIALIZED,
                    fixture.reconciler.reconcileOne()
            );
            assertEquals(1L, fixture.snapshotCount(sessionId));
        }
    }

    @Test
    void standaloneMaterializerStillStartsAndCommitsItsOwnRequiredTransaction() {
        try (Fixture fixture = fixture()) {
            long userId = fixture.insertUser();
            long sessionId = fixture.insertPostActivationSession(userId, 1000.0);

            DistanceAnalysisSnapshot snapshot =
                    fixture.materializer.materialize(sessionId).orElseThrow();

            assertEquals(1000L, snapshot.canonicalMetres());
            assertEquals(1L, fixture.snapshotCount(sessionId));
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
        private final List<Long> userIds = new ArrayList<>();
        private final DistanceSnapshotMaterializer materializer;
        private final DistanceSnapshotReconciler reconciler;

        private Fixture(DriverManagerDataSource dataSource) {
            context = new AnnotationConfigApplicationContext();
            context.register(TransactionConfiguration.class);
            context.registerBean(DataSource.class, () -> dataSource);
            context.registerBean(
                    PlatformTransactionManager.class,
                    () -> new DataSourceTransactionManager(dataSource)
            );
            context.registerBean(
                    NamedParameterJdbcTemplate.class,
                    () -> new NamedParameterJdbcTemplate(dataSource)
            );
            context.registerBean(DistanceSnapshotRepository.class);
            context.registerBean(DistanceSnapshotMaterializer.class);
            context.registerBean(DistanceSnapshotReconciler.class);
            context.refresh();
            jdbc = JdbcClient.create(dataSource);
            transactionManager = context.getBean(PlatformTransactionManager.class);
            materializer = context.getBean(DistanceSnapshotMaterializer.class);
            reconciler = context.getBean(DistanceSnapshotReconciler.class);
        }

        private long preActivationSession() {
            return jdbc.sql("""
                    SELECT rs.session_id
                    FROM run_session rs
                    JOIN users u ON u.user_id = rs.user_id
                    WHERE u.email = 'snapshot-pre-activation@example.invalid'
                    """).query(Long.class).single();
        }

        private long insertUser() {
            long userId = jdbc.sql("""
                    INSERT INTO users (email) VALUES (:email) RETURNING user_id
                    """).param("email", "distance-reconcile-" + UUID.randomUUID()
                            + "@example.invalid")
                    .query(Long.class)
                    .single();
            userIds.add(userId);
            return userId;
        }

        private long insertPostActivationSession(long userId, Double routeLength) {
            String sha = UUID.randomUUID().toString().replace("-", "").repeat(2);
            long sessionId = jdbc.sql("""
                    INSERT INTO run_session (
                        user_id, type, device_type, start_time, end_time,
                        finish_payload_schema_version, finish_payload_sha256
                    ) VALUES (
                        :userId, 'NORMAL', 'PHONE',
                        CURRENT_TIMESTAMP - INTERVAL '1 minute', CURRENT_TIMESTAMP,
                        1, :sha
                    ) RETURNING session_id
                    """).param("userId", userId)
                    .param("sha", sha)
                    .query(Long.class)
                    .single();
            if (routeLength != null) {
                jdbc.sql("""
                        INSERT INTO run_route (session_id, route_geom, length_m)
                        VALUES (
                            :sessionId,
                            ST_GeomFromText('LINESTRING Z (0 0 0, 1 1 0)', 5179),
                            :routeLength
                        )
                        """).param("sessionId", sessionId)
                        .param("routeLength", routeLength)
                        .update();
            }
            return sessionId;
        }

        private DistanceSnapshotReconciler.ReconciliationOutcome concurrentReconcile(
                CountDownLatch ready,
                CountDownLatch start
        ) throws InterruptedException {
            ready.countDown();
            start.await();
            return reconciler.reconcileOne();
        }

        private void holdSessionLock(
                long sessionId,
                CountDownLatch locked,
                CountDownLatch release
        ) {
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                jdbc.sql("""
                        SELECT session_id FROM run_session
                        WHERE session_id = :sessionId
                        FOR UPDATE
                        """).param("sessionId", sessionId).query(Long.class).single();
                locked.countDown();
                try {
                    if (!release.await(5, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("test lock release timeout");
                    }
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("test lock interrupted");
                }
            });
        }

        private void installFailingInsertTrigger() {
            jdbc.sql("""
                    CREATE FUNCTION fail_distance_snapshot_reconciliation_insert()
                    RETURNS trigger LANGUAGE plpgsql AS $$
                    BEGIN
                        RAISE EXCEPTION 'synthetic reconciliation rollback'
                            USING ERRCODE = '40001';
                    END;
                    $$
                    """).update();
            jdbc.sql("""
                    CREATE TRIGGER trg_fail_distance_snapshot_reconciliation_insert
                    BEFORE INSERT ON run_distance_analysis_snapshot
                    FOR EACH ROW EXECUTE FUNCTION
                        fail_distance_snapshot_reconciliation_insert()
                    """).update();
        }

        private void removeFailingInsertTrigger() {
            jdbc.sql("""
                    DROP TRIGGER IF EXISTS trg_fail_distance_snapshot_reconciliation_insert
                    ON run_distance_analysis_snapshot
                    """).update();
            jdbc.sql("""
                    DROP FUNCTION IF EXISTS fail_distance_snapshot_reconciliation_insert()
                    """).update();
        }

        private long sourceCount(long sessionId) {
            return jdbc.sql("""
                    SELECT count(*) FROM run_session WHERE session_id = :sessionId
                    """).param("sessionId", sessionId).query(Long.class).single();
        }

        private long snapshotCount(long sessionId) {
            return jdbc.sql("""
                    SELECT count(*) FROM run_distance_analysis_snapshot
                    WHERE source_session_id = :sessionId
                    """).param("sessionId", sessionId).query(Long.class).single();
        }

        private long totalSnapshotCount(long userId) {
            return jdbc.sql("""
                    SELECT count(*) FROM run_distance_analysis_snapshot
                    WHERE owner_user_id = :userId
                    """).param("userId", userId).query(Long.class).single();
        }

        private long snapshotId(long sessionId) {
            return jdbc.sql("""
                    SELECT analysis_snapshot_id FROM run_distance_analysis_snapshot
                    WHERE source_session_id = :sessionId
                    """).param("sessionId", sessionId).query(Long.class).single();
        }

        private String outcome(long sessionId) {
            return jdbc.sql("""
                    SELECT status || ':' || reason || ':' ||
                           COALESCE(canonical_metres::text, '')
                    FROM run_distance_analysis_snapshot
                    WHERE source_session_id = :sessionId
                    """).param("sessionId", sessionId).query(String.class).single();
        }

        @Override
        public void close() {
            removeFailingInsertTrigger();
            for (long userId : userIds) {
                jdbc.sql("DELETE FROM run_session WHERE user_id = :userId")
                        .param("userId", userId)
                        .update();
                jdbc.sql("DELETE FROM users WHERE user_id = :userId")
                        .param("userId", userId)
                        .update();
            }
            context.close();
        }
    }
}
