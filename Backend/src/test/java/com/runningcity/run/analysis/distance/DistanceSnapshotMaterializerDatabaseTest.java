package com.runningcity.run.analysis.distance;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DistanceSnapshotMaterializerDatabaseTest {

    @Test
    void eligibleSourcesPersistAvailableMissingAndEveryInvalidReason() {
        Fixture fixture = fixture();
        long userId = fixture.insertUser();
        long availableSession = fixture.insertSession(userId, "NORMAL", "PHONE", true, true);
        long missingSession = fixture.insertSession(userId, "NORMAL", "PHONE", true, true);
        long nonFiniteSession = fixture.insertSession(userId, "NORMAL", "PHONE", true, true);
        long negativeSession = fixture.insertSession(userId, "NORMAL", "PHONE", true, true);
        long overflowSession = fixture.insertSession(userId, "NORMAL", "PHONE", true, true);
        fixture.insertRoute(availableSession, 1234.5);
        fixture.insertRoute(nonFiniteSession, Double.NaN);
        fixture.insertRoute(negativeSession, -0.1);
        fixture.insertRoute(overflowSession, Double.MAX_VALUE);

        DistanceAnalysisSnapshot available = fixture.materialize(availableSession).orElseThrow();
        DistanceAnalysisSnapshot missing = fixture.materialize(missingSession).orElseThrow();
        DistanceAnalysisSnapshot nonFinite = fixture.materialize(nonFiniteSession).orElseThrow();
        DistanceAnalysisSnapshot negative = fixture.materialize(negativeSession).orElseThrow();
        DistanceAnalysisSnapshot overflow = fixture.materialize(overflowSession).orElseThrow();

        assertEquals(DistanceFact.Status.AVAILABLE, available.status());
        assertEquals(DistanceFact.Reason.NONE, available.reason());
        assertEquals(1235L, available.canonicalMetres());
        assertEquals(userId, available.ownerUserId());
        assertEquals("NORMAL", available.sourceRunType());
        assertEquals("PHONE", available.sourceDeviceType());
        assertEquals(DistanceFact.Source.ROUTE_DERIVED, available.source());
        assertEquals(DistanceFact.Unit.METRES, available.unit());
        assertEquals(DistanceSnapshotMaterializer.CONTRACT_VERSION,
                available.snapshotContractVersion());

        assertEquals(DistanceFact.Status.MISSING, missing.status());
        assertEquals(DistanceFact.Reason.SOURCE_MISSING, missing.reason());
        assertNull(missing.canonicalMetres());
        assertEquals(DistanceFact.Reason.NON_FINITE, nonFinite.reason());
        assertEquals(DistanceFact.Reason.NEGATIVE, negative.reason());
        assertEquals(DistanceFact.Reason.OUT_OF_RANGE, overflow.reason());
        assertEquals(5L, fixture.snapshotCount(userId));
    }

    @Test
    void unfinishedLegacyEntryAndWatchSourcesFailClosed() {
        Fixture fixture = fixture();
        long userId = fixture.insertUser();
        long unfinished = fixture.insertSession(userId, "NORMAL", "PHONE", false, false);
        long legacy = fixture.insertSession(userId, "NORMAL", "PHONE", true, false);
        long entry = fixture.insertSession(userId, "ENTRY", "PHONE", true, true);
        long watchCreateFinish = fixture.insertSession(userId, "NORMAL", "WATCH", true, true);
        long watchUpload = fixture.insertSession(userId, "NORMAL", "WATCH", true, false);

        for (long sessionId : List.of(
                unfinished, legacy, entry, watchCreateFinish, watchUpload
        )) {
            assertTrue(fixture.materialize(sessionId).isEmpty());
        }

        assertEquals(0L, fixture.snapshotCount(userId));
    }

    @Test
    void identicalSequentialAndConcurrentCreatorsReuseOnePersistedIdentity() throws Exception {
        Fixture fixture = fixture();
        long userId = fixture.insertUser();
        long sequentialSession = fixture.insertSession(
                userId, "NORMAL", "PHONE", true, true
        );
        fixture.insertRoute(sequentialSession, 500.0);

        long firstId = fixture.materialize(sequentialSession).orElseThrow().snapshotId();
        long secondId = fixture.materialize(sequentialSession).orElseThrow().snapshotId();

        assertEquals(firstId, secondId);
        assertEquals(1L, fixture.snapshotCountForSession(sequentialSession));

        long concurrentSession = fixture.insertSession(
                userId, "NORMAL", "PHONE", true, true
        );
        fixture.insertRoute(concurrentSession, 750.0);
        List<Long> resultIds = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            Future<Long> first = executor.submit(() ->
                    fixture.concurrentMaterialize(concurrentSession, ready, start));
            Future<Long> second = executor.submit(() ->
                    fixture.concurrentMaterialize(concurrentSession, ready, start));
            ready.await();
            start.countDown();
            resultIds.add(first.get());
            resultIds.add(second.get());
        }

        assertEquals(resultIds.get(0), resultIds.get(1));
        assertEquals(1L, fixture.snapshotCountForSession(concurrentSession));
    }

    @Test
    void conflictingPayloadRaisesInvariantErrorAndNeverOverwritesFirstWinner() {
        Fixture fixture = fixture();
        long userId = fixture.insertUser();
        long sessionId = fixture.insertSession(userId, "NORMAL", "PHONE", true, true);
        fixture.insertRoute(sessionId, 900.0);
        long forgedId = fixture.insertForgedMissingSnapshot(sessionId, userId);

        DistanceSnapshotMaterializationException failure = assertThrows(
                DistanceSnapshotMaterializationException.class,
                () -> fixture.materialize(sessionId)
        );

        assertEquals(
                DistanceSnapshotMaterializationException.ErrorCode.CONFLICT_PAYLOAD_MISMATCH,
                failure.getErrorCode()
        );
        assertEquals(forgedId, fixture.snapshotId(sessionId));
        assertEquals("MISSING", fixture.snapshotStatus(sessionId));
        assertNull(fixture.snapshotCanonicalMetres(sessionId));
        assertEquals(1L, fixture.snapshotCountForSession(sessionId));
    }

    @Test
    void clientSummaryDistanceIsNeverUsedWhenRouteIsMissing() {
        Fixture fixture = fixture();
        long userId = fixture.insertUser();
        long sessionId = fixture.insertSession(userId, "NORMAL", "PHONE", true, true);
        fixture.setClientSummaryDistance(sessionId, 4242.0);

        DistanceAnalysisSnapshot snapshot = fixture.materialize(sessionId).orElseThrow();

        assertEquals(DistanceFact.Status.MISSING, snapshot.status());
        assertEquals(DistanceFact.Reason.SOURCE_MISSING, snapshot.reason());
        assertNull(snapshot.canonicalMetres());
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

    private static final class Fixture {
        private final JdbcClient jdbc;
        private final TransactionTemplate transaction;
        private final DistanceSnapshotMaterializer materializer;

        private Fixture(DriverManagerDataSource dataSource) {
            NamedParameterJdbcTemplate named = new NamedParameterJdbcTemplate(dataSource);
            jdbc = JdbcClient.create(dataSource);
            transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
            materializer = new DistanceSnapshotMaterializer(
                    new DistanceSnapshotRepository(named)
            );
        }

        private Optional<DistanceAnalysisSnapshot> materialize(long sessionId) {
            return transaction.execute(status -> materializer.materialize(sessionId));
        }

        private long concurrentMaterialize(
                long sessionId,
                CountDownLatch ready,
                CountDownLatch start
        ) throws InterruptedException {
            ready.countDown();
            start.await();
            return materialize(sessionId).orElseThrow().snapshotId();
        }

        private long insertUser() {
            return jdbc.sql("INSERT INTO users (email) VALUES (:email) RETURNING user_id")
                    .param("email", "distance-materializer-" + UUID.randomUUID()
                            + "@example.invalid")
                    .query(Long.class)
                    .single();
        }

        private long insertSession(
                long userId,
                String runType,
                String deviceType,
                boolean finalized,
                boolean fingerprinted
        ) {
            String sha = fingerprinted ? UUID.randomUUID().toString().replace("-", "")
                    .repeat(2) : null;
            return jdbc.sql("""
                    INSERT INTO run_session (
                        user_id, type, device_type, start_time, end_time,
                        finish_payload_schema_version, finish_payload_sha256
                    ) VALUES (
                        :userId, :runType, :deviceType,
                        CURRENT_TIMESTAMP - INTERVAL '1 minute',
                        CASE WHEN :finalized THEN CURRENT_TIMESTAMP ELSE NULL END,
                        CASE WHEN :fingerprinted THEN 1 ELSE NULL END,
                        :sha
                    ) RETURNING session_id
                    """).param("userId", userId)
                    .param("runType", runType)
                    .param("deviceType", deviceType)
                    .param("finalized", finalized)
                    .param("fingerprinted", fingerprinted)
                    .param("sha", sha)
                    .query(Long.class)
                    .single();
        }

        private void insertRoute(long sessionId, double lengthMetres) {
            jdbc.sql("""
                    INSERT INTO run_route (session_id, route_geom, length_m)
                    VALUES (
                        :sessionId,
                        ST_GeomFromText('LINESTRING Z (0 0 0, 1 1 0)', 5179),
                        :lengthMetres
                    )
                    """).param("sessionId", sessionId)
                    .param("lengthMetres", lengthMetres)
                    .update();
        }

        private void setClientSummaryDistance(long sessionId, double distanceMetres) {
            jdbc.sql("UPDATE run_session SET total_distance = :distance WHERE session_id = :id")
                    .param("distance", distanceMetres)
                    .param("id", sessionId)
                    .update();
        }

        private long insertForgedMissingSnapshot(long sessionId, long userId) {
            return jdbc.sql("""
                    INSERT INTO run_distance_analysis_snapshot (
                        source_session_id, owner_user_id,
                        source_run_type, source_device_type,
                        source_finish_schema_version, source_finish_sha256,
                        snapshot_contract_version, source, unit, status, reason
                    )
                    SELECT
                        session_id, :userId, type, device_type,
                        finish_payload_schema_version, finish_payload_sha256,
                        'RCV2-DISTANCE-SNAPSHOT-001', 'ROUTE_DERIVED', 'METRES',
                        'MISSING', 'SOURCE_MISSING'
                    FROM run_session WHERE session_id = :sessionId
                    RETURNING analysis_snapshot_id
                    """).param("sessionId", sessionId)
                    .param("userId", userId)
                    .query(Long.class)
                    .single();
        }

        private long snapshotCount(long userId) {
            return jdbc.sql("""
                    SELECT count(*) FROM run_distance_analysis_snapshot
                    WHERE owner_user_id = :userId
                    """).param("userId", userId).query(Long.class).single();
        }

        private long snapshotCountForSession(long sessionId) {
            return jdbc.sql("""
                    SELECT count(*) FROM run_distance_analysis_snapshot
                    WHERE source_session_id = :sessionId
                    """).param("sessionId", sessionId).query(Long.class).single();
        }

        private long snapshotId(long sessionId) {
            return jdbc.sql("""
                    SELECT analysis_snapshot_id FROM run_distance_analysis_snapshot
                    WHERE source_session_id = :sessionId
                    """).param("sessionId", sessionId).query(Long.class).single();
        }

        private String snapshotStatus(long sessionId) {
            return jdbc.sql("""
                    SELECT status FROM run_distance_analysis_snapshot
                    WHERE source_session_id = :sessionId
                    """).param("sessionId", sessionId).query(String.class).single();
        }

        private Long snapshotCanonicalMetres(long sessionId) {
            return jdbc.sql("""
                    SELECT canonical_metres FROM run_distance_analysis_snapshot
                    WHERE source_session_id = :sessionId
                    """).param("sessionId", sessionId).query(Long.class).optional().orElse(null);
        }
    }
}
