package com.runningcity.run.analysis.distance;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class DistanceSnapshotSchemaDatabaseTest {

    @Test
    void acceptsEveryBoundedOutcomeAndUsesDatabaseTime() {
        Fixture fixture = fixture();
        long userId = fixture.insertUser();
        long availableSession = fixture.insertEligibleSession(userId, "a".repeat(64));
        long missingSession = fixture.insertEligibleSession(userId, "b".repeat(64));
        long invalidSession = fixture.insertEligibleSession(userId, "c".repeat(64));

        fixture.insertSnapshot(availableSession, userId, "AVAILABLE", "NONE", 1235L);
        fixture.insertSnapshot(missingSession, userId, "MISSING", "SOURCE_MISSING", null);
        fixture.insertSnapshot(invalidSession, userId, "INVALID", "NON_FINITE", null);

        assertEquals(3L, fixture.snapshotCount(userId));
        assertEquals(0L, fixture.nullCalculationTimeCount(userId));
    }

    @Test
    void rejectsContradictoryPayloadAndInvalidSourceMetadata() {
        Fixture fixture = fixture();
        long userId = fixture.insertUser();
        long sessionId = fixture.insertEligibleSession(userId, "d".repeat(64));

        assertThrows(DataAccessException.class, () ->
                fixture.insertSnapshot(sessionId, userId, "AVAILABLE", "NONE", null));
        assertThrows(DataAccessException.class, () ->
                fixture.insertSnapshot(sessionId, userId, "MISSING", "SOURCE_MISSING", 1L));
        assertThrows(DataAccessException.class, () -> fixture.jdbc.sql("""
                INSERT INTO run_distance_analysis_snapshot (
                    source_session_id, owner_user_id,
                    source_run_type, source_device_type,
                    source_finish_schema_version, source_finish_sha256,
                    snapshot_contract_version, source, unit, status, reason
                ) VALUES (
                    :sessionId, :userId, 'ENTRY', 'PHONE', 1, :sha,
                    'RCV2-DISTANCE-SNAPSHOT-001', 'ROUTE_DERIVED', 'METRES',
                    'MISSING', 'SOURCE_MISSING'
                )
                """).param("sessionId", sessionId)
                .param("userId", userId)
                .param("sha", "D".repeat(64))
                .update());
    }

    @Test
    void semanticIdentityIsUniqueAndRetainedRowsCannotBeUpdated() {
        Fixture fixture = fixture();
        long userId = fixture.insertUser();
        long sessionId = fixture.insertEligibleSession(userId, "e".repeat(64));
        long snapshotId = fixture.insertSnapshot(
                sessionId, userId, "AVAILABLE", "NONE", 500L
        );

        assertThrows(DataAccessException.class, () ->
                fixture.insertSnapshot(sessionId, userId, "AVAILABLE", "NONE", 500L));
        assertThrows(DataAccessException.class, () -> fixture.jdbc.sql("""
                UPDATE run_distance_analysis_snapshot
                SET canonical_metres = 501
                WHERE analysis_snapshot_id = :snapshotId
                """).param("snapshotId", snapshotId).update());

        assertEquals(500L, fixture.canonicalMetres(snapshotId));
    }

    @Test
    void deletingSourceSessionUsesExistingRetentionCascade() {
        Fixture fixture = fixture();
        long userId = fixture.insertUser();
        long sessionId = fixture.insertEligibleSession(userId, "f".repeat(64));
        fixture.insertSnapshot(sessionId, userId, "MISSING", "SOURCE_MISSING", null);

        fixture.jdbc.sql("DELETE FROM run_session WHERE session_id = :sessionId")
                .param("sessionId", sessionId)
                .update();

        assertEquals(0L, fixture.snapshotCount(userId));
    }

    private Fixture fixture() {
        String url = System.getenv("AI_RECOVERY_DB_URL");
        Assumptions.assumeTrue(url != null, "run through tools/ai_recovery_db_contract.py");
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                url,
                System.getenv("AI_RECOVERY_DB_USER"),
                System.getenv("AI_RECOVERY_DB_PASSWORD")
        );
        return new Fixture(JdbcClient.create(dataSource));
    }

    private static final class Fixture {
        private final JdbcClient jdbc;

        private Fixture(JdbcClient jdbc) {
            this.jdbc = jdbc;
        }

        private long insertUser() {
            return jdbc.sql("INSERT INTO users (email) VALUES (:email) RETURNING user_id")
                    .param("email", "distance-schema-" + UUID.randomUUID() + "@example.invalid")
                    .query(Long.class)
                    .single();
        }

        private long insertEligibleSession(long userId, String sha) {
            return jdbc.sql("""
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
        }

        private long insertSnapshot(
                long sessionId,
                long userId,
                String status,
                String reason,
                Long canonicalMetres
        ) {
            return jdbc.sql("""
                    INSERT INTO run_distance_analysis_snapshot (
                        source_session_id, owner_user_id,
                        source_run_type, source_device_type,
                        source_finish_schema_version, source_finish_sha256,
                        snapshot_contract_version, source, unit,
                        status, reason, canonical_metres
                    )
                    SELECT
                        session_id, user_id, type, device_type,
                        finish_payload_schema_version, finish_payload_sha256,
                        'RCV2-DISTANCE-SNAPSHOT-001', 'ROUTE_DERIVED', 'METRES',
                        :status, :reason, :canonicalMetres
                    FROM run_session
                    WHERE session_id = :sessionId AND user_id = :userId
                    RETURNING analysis_snapshot_id
                    """).param("sessionId", sessionId)
                    .param("userId", userId)
                    .param("status", status)
                    .param("reason", reason)
                    .param("canonicalMetres", canonicalMetres)
                    .query(Long.class)
                    .single();
        }

        private long snapshotCount(long userId) {
            return jdbc.sql("""
                    SELECT count(*) FROM run_distance_analysis_snapshot
                    WHERE owner_user_id = :userId
                    """).param("userId", userId).query(Long.class).single();
        }

        private long nullCalculationTimeCount(long userId) {
            return jdbc.sql("""
                    SELECT count(*) FROM run_distance_analysis_snapshot
                    WHERE owner_user_id = :userId AND calculated_at IS NULL
                    """).param("userId", userId).query(Long.class).single();
        }

        private long canonicalMetres(long snapshotId) {
            return jdbc.sql("""
                    SELECT canonical_metres FROM run_distance_analysis_snapshot
                    WHERE analysis_snapshot_id = :snapshotId
                    """).param("snapshotId", snapshotId).query(Long.class).single();
        }
    }
}
