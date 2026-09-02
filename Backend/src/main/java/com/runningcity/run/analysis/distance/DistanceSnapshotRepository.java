package com.runningcity.run.analysis.distance;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class DistanceSnapshotRepository {

    private final NamedParameterJdbcTemplate jdbc;

    public Optional<DistanceSnapshotSource> findEligibleSource(long sessionId) {
        String sql = """
                SELECT
                    rs.session_id,
                    rs.user_id,
                    rs.type,
                    rs.device_type,
                    rs.finish_payload_schema_version,
                    rs.finish_payload_sha256,
                    rr.length_m
                FROM run_session rs
                LEFT JOIN run_route rr ON rr.session_id = rs.session_id
                WHERE rs.session_id = :sessionId
                  AND rs.type = 'NORMAL'
                  AND rs.device_type = 'PHONE'
                  AND rs.end_time IS NOT NULL
                  AND rs.finish_payload_schema_version = 1
                  AND rs.finish_payload_sha256 IS NOT NULL
                """;

        List<DistanceSnapshotSource> sources = jdbc.query(
                sql,
                new MapSqlParameterSource("sessionId", sessionId),
                (rs, rowNumber) -> mapSource(rs)
        );
        return sources.stream().findFirst();
    }

    public Optional<DistanceSnapshotSource> claimNextMissingAfterActivation(
            String contractVersion
    ) {
        String sql = """
                SELECT
                    rs.session_id,
                    rs.user_id,
                    rs.type,
                    rs.device_type,
                    rs.finish_payload_schema_version,
                    rs.finish_payload_sha256,
                    rr.length_m
                FROM distance_snapshot_contract_activation activation
                JOIN run_session rs
                  ON rs.updated_at >= activation.activated_at
                LEFT JOIN run_route rr ON rr.session_id = rs.session_id
                WHERE activation.snapshot_contract_version = :snapshotContractVersion
                  AND rs.type = 'NORMAL'
                  AND rs.device_type = 'PHONE'
                  AND rs.end_time IS NOT NULL
                  AND rs.finish_payload_schema_version = 1
                  AND rs.finish_payload_sha256 IS NOT NULL
                  AND NOT EXISTS (
                      SELECT 1
                      FROM run_distance_analysis_snapshot snapshot
                      WHERE snapshot.source_session_id = rs.session_id
                        AND snapshot.source_finish_schema_version =
                            rs.finish_payload_schema_version
                        AND snapshot.source_finish_sha256 = rs.finish_payload_sha256
                        AND snapshot.snapshot_contract_version =
                            activation.snapshot_contract_version
                  )
                ORDER BY rs.updated_at, rs.session_id
                LIMIT 1
                FOR UPDATE OF rs SKIP LOCKED
                """;

        return jdbc.query(
                sql,
                new MapSqlParameterSource("snapshotContractVersion", contractVersion),
                (rs, rowNumber) -> mapSource(rs)
        ).stream().findFirst();
    }

    public Optional<DistanceAnalysisSnapshot> insert(
            DistanceSnapshotSource source,
            String contractVersion,
            DistanceFact fact
    ) {
        String sql = """
                INSERT INTO run_distance_analysis_snapshot (
                    source_session_id,
                    owner_user_id,
                    source_run_type,
                    source_device_type,
                    source_finish_schema_version,
                    source_finish_sha256,
                    snapshot_contract_version,
                    source,
                    unit,
                    status,
                    reason,
                    canonical_metres
                ) VALUES (
                    :sourceSessionId,
                    :ownerUserId,
                    :sourceRunType,
                    :sourceDeviceType,
                    :sourceFinishSchemaVersion,
                    :sourceFinishSha256,
                    :snapshotContractVersion,
                    :source,
                    :unit,
                    :status,
                    :reason,
                    :canonicalMetres
                )
                ON CONFLICT (
                    source_session_id,
                    source_finish_schema_version,
                    source_finish_sha256,
                    snapshot_contract_version
                ) DO NOTHING
                RETURNING *
                """;

        return jdbc.query(
                sql,
                parameters(source, contractVersion, fact),
                (rs, rowNumber) -> mapSnapshot(rs)
        ).stream().findFirst();
    }

    public Optional<DistanceAnalysisSnapshot> findByIdentity(
            DistanceSnapshotSource source,
            String contractVersion
    ) {
        String sql = """
                SELECT *
                FROM run_distance_analysis_snapshot
                WHERE source_session_id = :sourceSessionId
                  AND source_finish_schema_version = :sourceFinishSchemaVersion
                  AND source_finish_sha256 = :sourceFinishSha256
                  AND snapshot_contract_version = :snapshotContractVersion
                """;

        return jdbc.query(
                sql,
                parameters(source, contractVersion, null),
                (rs, rowNumber) -> mapSnapshot(rs)
        ).stream().findFirst();
    }

    private MapSqlParameterSource parameters(
            DistanceSnapshotSource source,
            String contractVersion,
            DistanceFact fact
    ) {
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("sourceSessionId", source.sessionId())
                .addValue("ownerUserId", source.ownerUserId())
                .addValue("sourceRunType", source.runType())
                .addValue("sourceDeviceType", source.deviceType())
                .addValue("sourceFinishSchemaVersion", source.finishSchemaVersion())
                .addValue("sourceFinishSha256", source.finishSha256())
                .addValue("snapshotContractVersion", contractVersion);
        if (fact != null) {
            parameters
                    .addValue("source", fact.source().name())
                    .addValue("unit", fact.unit().name())
                    .addValue("status", fact.status().name())
                    .addValue("reason", fact.reason().name())
                    .addValue("canonicalMetres", fact.canonicalMetres());
        }
        return parameters;
    }

    private DistanceAnalysisSnapshot mapSnapshot(ResultSet rs) throws SQLException {
        OffsetDateTime calculatedAt = rs.getObject("calculated_at", OffsetDateTime.class);
        return new DistanceAnalysisSnapshot(
                rs.getLong("analysis_snapshot_id"),
                rs.getLong("source_session_id"),
                rs.getLong("owner_user_id"),
                rs.getString("source_run_type"),
                rs.getString("source_device_type"),
                rs.getShort("source_finish_schema_version"),
                rs.getString("source_finish_sha256"),
                rs.getString("snapshot_contract_version"),
                DistanceFact.Source.valueOf(rs.getString("source")),
                DistanceFact.Unit.valueOf(rs.getString("unit")),
                DistanceFact.Status.valueOf(rs.getString("status")),
                rs.getObject("canonical_metres", Long.class),
                DistanceFact.Reason.valueOf(rs.getString("reason")),
                calculatedAt.toInstant()
        );
    }

    private DistanceSnapshotSource mapSource(ResultSet rs) throws SQLException {
        return new DistanceSnapshotSource(
                rs.getLong("session_id"),
                rs.getLong("user_id"),
                rs.getString("type"),
                rs.getString("device_type"),
                rs.getShort("finish_payload_schema_version"),
                rs.getString("finish_payload_sha256"),
                rs.getObject("length_m", Double.class)
        );
    }
}
