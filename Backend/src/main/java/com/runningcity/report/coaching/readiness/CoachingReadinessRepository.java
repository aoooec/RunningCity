package com.runningcity.report.coaching.readiness;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class CoachingReadinessRepository {
    static final String READINESS_CONTRACT_VERSION = "RCV2-COACHING-READINESS-001";
    static final String DISTANCE_CONTRACT_VERSION = "RCV2-DISTANCE-SNAPSHOT-001";

    private final JdbcClient jdbc;

    public Optional<CoachingReadinessSource> lockReadySource(long sessionId) {
        return jdbc.sql(readySourceSql("AND session.session_id = :sessionId", ""))
                .param("sessionId", sessionId)
                .param("readinessContract", READINESS_CONTRACT_VERSION)
                .param("distanceContract", DISTANCE_CONTRACT_VERSION)
                .query(this::mapSource)
                .optional();
    }

    public Optional<CoachingReadinessSourceSet> insert(CoachingReadinessSource source) {
        return jdbc.sql("""
                INSERT INTO coaching_generation_source_set (
                    owner_user_id,
                    session_id,
                    source_finish_schema_version,
                    source_finish_sha256,
                    distance_snapshot_id,
                    distance_snapshot_contract_version,
                    reflection_terminal_reason,
                    reflection_terminal_at,
                    terminal_reflection_version_no,
                    terminal_reflection_updated_at,
                    readiness_contract_version
                ) VALUES (
                    :ownerUserId,
                    :sessionId,
                    :sourceFinishSchemaVersion,
                    :sourceFinishSha256,
                    :distanceSnapshotId,
                    :distanceSnapshotContractVersion,
                    :reflectionTerminalReason,
                    :reflectionTerminalAt,
                    :terminalReflectionVersionNo,
                    :terminalReflectionUpdatedAt,
                    :readinessContractVersion
                )
                ON CONFLICT (session_id, readiness_contract_version) DO NOTHING
                RETURNING *
                """)
                .param("ownerUserId", source.ownerUserId())
                .param("sessionId", source.sessionId())
                .param("sourceFinishSchemaVersion", source.sourceFinishSchemaVersion())
                .param("sourceFinishSha256", source.sourceFinishSha256())
                .param("distanceSnapshotId", source.distanceSnapshotId())
                .param(
                        "distanceSnapshotContractVersion",
                        source.distanceSnapshotContractVersion()
                )
                .param("reflectionTerminalReason", source.reflectionTerminalReason())
                .param("reflectionTerminalAt", offset(source.reflectionTerminalAt()))
                .param("terminalReflectionVersionNo", source.terminalReflectionVersionNo())
                .param(
                        "terminalReflectionUpdatedAt",
                        offset(source.terminalReflectionUpdatedAt())
                )
                .param("readinessContractVersion", source.readinessContractVersion())
                .query(this::mapSourceSet)
                .optional();
    }

    public Optional<CoachingReadinessSourceSet> findByIdentity(
            long sessionId,
            String readinessContractVersion
    ) {
        return jdbc.sql("""
                SELECT *
                FROM coaching_generation_source_set
                WHERE session_id = :sessionId
                  AND readiness_contract_version = :readinessContractVersion
                """)
                .param("sessionId", sessionId)
                .param("readinessContractVersion", readinessContractVersion)
                .query(this::mapSourceSet)
                .optional();
    }

    String readySourceSql(String extraPredicate, String orderAndLimit) {
        return """
                SELECT
                    session.user_id AS owner_user_id,
                    session.session_id,
                    session.finish_payload_schema_version AS source_finish_schema_version,
                    session.finish_payload_sha256 AS source_finish_sha256,
                    snapshot.analysis_snapshot_id AS distance_snapshot_id,
                    snapshot.snapshot_contract_version AS distance_snapshot_contract_version,
                    session.reflection_terminal_reason,
                    session.reflection_terminal_at,
                    reflection.version_no AS terminal_reflection_version_no,
                    reflection.updated_at AS terminal_reflection_updated_at,
                    activation.readiness_contract_version
                FROM coaching_readiness_contract_activation activation
                JOIN run_session session
                  ON session.reflection_wait_started_at >= activation.activated_at
                JOIN run_distance_analysis_snapshot snapshot
                  ON snapshot.source_session_id = session.session_id
                 AND snapshot.owner_user_id = session.user_id
                 AND snapshot.source_finish_schema_version =
                     session.finish_payload_schema_version
                 AND snapshot.source_finish_sha256 = session.finish_payload_sha256
                 AND snapshot.snapshot_contract_version = :distanceContract
                LEFT JOIN run_reflection_version reflection
                  ON session.reflection_terminal_reason = 'SUBMITTED'
                 AND reflection.session_id = session.session_id
                 AND reflection.version_no = 1
                 AND reflection.updated_at = session.reflection_terminal_at
                WHERE activation.readiness_contract_version = :readinessContract
                  AND session.type = 'NORMAL'
                  AND session.device_type = 'PHONE'
                  AND session.end_time IS NOT NULL
                  AND session.finish_payload_schema_version = 1
                  AND session.finish_payload_sha256 IS NOT NULL
                  AND session.reflection_terminal_reason IS NOT NULL
                  AND (
                      (
                          session.reflection_terminal_reason = 'SUBMITTED'
                          AND reflection.version_no = 1
                      )
                      OR session.reflection_terminal_reason IN (
                          'SKIPPED_BY_USER', 'TIMED_OUT'
                      )
                  )
                """ + extraPredicate + "\nFOR UPDATE OF session SKIP LOCKED\n" + orderAndLimit;
    }

    private CoachingReadinessSource mapSource(ResultSet rs, int rowNumber) throws SQLException {
        return new CoachingReadinessSource(
                rs.getLong("owner_user_id"),
                rs.getLong("session_id"),
                rs.getShort("source_finish_schema_version"),
                rs.getString("source_finish_sha256"),
                rs.getLong("distance_snapshot_id"),
                rs.getString("distance_snapshot_contract_version"),
                rs.getString("reflection_terminal_reason"),
                instant(rs, "reflection_terminal_at"),
                rs.getObject("terminal_reflection_version_no", Integer.class),
                instant(rs, "terminal_reflection_updated_at"),
                rs.getString("readiness_contract_version")
        );
    }

    private CoachingReadinessSourceSet mapSourceSet(ResultSet rs, int rowNumber)
            throws SQLException {
        return new CoachingReadinessSourceSet(
                rs.getLong("source_set_id"),
                rs.getLong("owner_user_id"),
                rs.getLong("session_id"),
                rs.getShort("source_finish_schema_version"),
                rs.getString("source_finish_sha256"),
                rs.getLong("distance_snapshot_id"),
                rs.getString("distance_snapshot_contract_version"),
                rs.getString("reflection_terminal_reason"),
                instant(rs, "reflection_terminal_at"),
                rs.getObject("terminal_reflection_version_no", Integer.class),
                instant(rs, "terminal_reflection_updated_at"),
                rs.getString("readiness_contract_version"),
                instant(rs, "ready_at")
        );
    }

    private OffsetDateTime offset(java.time.Instant value) {
        return value == null ? null : value.atOffset(java.time.ZoneOffset.UTC);
    }

    private java.time.Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
