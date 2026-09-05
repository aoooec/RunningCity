package com.runningcity.report.coaching.evaluation;

import com.runningcity.run.analysis.distance.DistanceFact;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class MissionEvaluationRepository {
    private final JdbcClient jdbc;

    public Optional<Long> findSelectedOwner(long sessionId) {
        return jdbc.sql("""
                SELECT user_id FROM run_session
                WHERE session_id=:session
                  AND coaching_generation_lane='COACHING_V1'
                  AND coaching_binding_contract_version=
                      'RCV2-COACHING-SESSION-BINDING-001'
                  AND coaching_cancelled_at IS NULL
                """).param("session", sessionId).query(Long.class).optional();
    }

    public boolean lockOwner(long ownerUserId) {
        return jdbc.sql("SELECT user_id FROM users WHERE user_id=:owner FOR UPDATE")
                .param("owner", ownerUserId).query(Long.class).optional().isPresent();
    }

    public Optional<Source> findSourceForUpdate(long sessionId, long ownerUserId) {
        return jdbc.sql("""
                SELECT run.session_id, run.user_id, run.coaching_mission_at_start_id,
                       run.finish_payload_schema_version, run.finish_payload_sha256,
                       mission.status AS mission_status,
                       mission.criteria_version, mission.criteria_sha256,
                       mission.metric, mission.operator, mission.unit,
                       mission.target_metres,
                       snapshot.analysis_snapshot_id,
                       snapshot.snapshot_contract_version,
                       snapshot.status AS distance_status,
                       snapshot.reason AS distance_reason,
                       snapshot.canonical_metres
                FROM run_session run
                JOIN run_coaching_mission mission
                  ON mission.mission_id=run.coaching_mission_at_start_id
                 AND mission.owner_user_id=run.user_id
                JOIN run_distance_analysis_snapshot snapshot
                  ON snapshot.source_session_id=run.session_id
                 AND snapshot.owner_user_id=run.user_id
                 AND snapshot.source_finish_schema_version=run.finish_payload_schema_version
                 AND snapshot.source_finish_sha256=run.finish_payload_sha256
                 AND snapshot.snapshot_contract_version='RCV2-DISTANCE-SNAPSHOT-001'
                WHERE run.session_id=:session AND run.user_id=:owner
                  AND run.coaching_generation_lane='COACHING_V1'
                  AND run.coaching_binding_contract_version=
                      'RCV2-COACHING-SESSION-BINDING-001'
                  AND run.type='NORMAL' AND run.device_type='PHONE'
                  AND run.end_time IS NOT NULL
                  AND run.coaching_cancelled_at IS NULL
                  AND run.finish_payload_schema_version=1
                FOR UPDATE OF run, mission
                """).param("session", sessionId).param("owner", ownerUserId)
                .query(this::mapSource).optional();
    }

    public Optional<Stored> findStored(long sessionId, String evaluatorVersion) {
        return jdbc.sql("""
                SELECT evaluation_id, owner_user_id, session_id, mission_id,
                       evaluator_version, criteria_version, criteria_sha256,
                       metric, operator, unit, target_metres,
                       distance_snapshot_id, source_finish_schema_version,
                       source_finish_sha256, distance_snapshot_contract_version,
                       distance_status, distance_reason, distance_metres,
                       outcome, outcome_reason, completion_applied
                FROM run_coaching_mission_evaluation
                WHERE session_id=:session AND evaluator_version=:version
                """).param("session", sessionId).param("version", evaluatorVersion)
                .query(this::mapStored).optional();
    }

    public boolean completeMission(long missionId, long sessionId) {
        return jdbc.sql("""
                UPDATE run_coaching_mission
                SET status='COMPLETED', terminal_at=clock_timestamp(),
                    completed_by_session_id=:session
                WHERE mission_id=:mission AND status='ACTIVE'
                """).param("mission", missionId).param("session", sessionId)
                .update() == 1;
    }

    public Stored insert(
            Source source,
            String evaluatorVersion,
            DistanceMissionEvaluation result,
            boolean completionApplied
    ) {
        return jdbc.sql("""
                INSERT INTO run_coaching_mission_evaluation (
                    owner_user_id, session_id, mission_id, evaluator_version,
                    criteria_version, criteria_sha256, metric, operator, unit,
                    target_metres, distance_snapshot_id,
                    source_finish_schema_version, source_finish_sha256,
                    distance_snapshot_contract_version, distance_status,
                    distance_reason, distance_metres, outcome, outcome_reason,
                    completion_applied
                ) VALUES (
                    :owner, :session, :mission, :evaluator,
                    :criteriaVersion, :criteriaSha, :metric, :operator, :unit,
                    :target, :snapshot, :finishVersion, :finishSha,
                    :snapshotContract, :distanceStatus, :distanceReason,
                    :distanceMetres, :outcome, :outcomeReason,
                    :completionApplied
                ) RETURNING *
                """).param("owner", source.ownerUserId())
                .param("session", source.sessionId())
                .param("mission", source.missionId())
                .param("evaluator", evaluatorVersion)
                .param("criteriaVersion", source.criteriaVersion())
                .param("criteriaSha", source.criteriaSha256())
                .param("metric", source.metric()).param("operator", source.operator())
                .param("unit", source.unit()).param("target", source.targetMetres())
                .param("snapshot", source.snapshotId())
                .param("finishVersion", source.finishSchemaVersion())
                .param("finishSha", source.finishSha256())
                .param("snapshotContract", source.snapshotContractVersion())
                .param("distanceStatus", source.distanceStatus().name())
                .param("distanceReason", source.distanceReason().name())
                .param("distanceMetres", source.distanceMetres())
                .param("outcome", result.outcome().name())
                .param("outcomeReason", result.reason().name())
                .param("completionApplied", completionApplied)
                .query(this::mapStored).single();
    }

    public Optional<Claim> claimNextMissing() {
        return jdbc.sql("""
                SELECT run.session_id, run.user_id
                FROM users owner
                JOIN run_session run ON run.user_id=owner.user_id
                JOIN run_distance_analysis_snapshot snapshot
                  ON snapshot.source_session_id=run.session_id
                 AND snapshot.owner_user_id=run.user_id
                 AND snapshot.source_finish_schema_version=run.finish_payload_schema_version
                 AND snapshot.source_finish_sha256=run.finish_payload_sha256
                 AND snapshot.snapshot_contract_version='RCV2-DISTANCE-SNAPSHOT-001'
                WHERE run.coaching_generation_lane='COACHING_V1'
                  AND run.coaching_binding_contract_version=
                      'RCV2-COACHING-SESSION-BINDING-001'
                  AND run.coaching_mission_at_start_id IS NOT NULL
                  AND run.type='NORMAL' AND run.device_type='PHONE'
                  AND run.end_time IS NOT NULL
                  AND run.coaching_cancelled_at IS NULL
                  AND NOT EXISTS (
                    SELECT 1 FROM run_coaching_mission_evaluation evaluation
                    WHERE evaluation.session_id=run.session_id
                      AND evaluation.evaluator_version='RCV2-MISSION-EVALUATOR-001'
                  )
                ORDER BY run.updated_at, run.session_id
                LIMIT 1
                FOR UPDATE OF owner SKIP LOCKED
                """).query((rs, row) -> new Claim(
                        rs.getLong("session_id"), rs.getLong("user_id")
                )).optional();
    }

    private Source mapSource(ResultSet rs, int row) throws SQLException {
        return new Source(
                rs.getLong("session_id"), rs.getLong("user_id"),
                rs.getLong("coaching_mission_at_start_id"),
                rs.getString("mission_status"), rs.getString("criteria_version"),
                rs.getString("criteria_sha256"), rs.getString("metric"),
                rs.getString("operator"), rs.getString("unit"),
                rs.getLong("target_metres"), rs.getLong("analysis_snapshot_id"),
                rs.getShort("finish_payload_schema_version"),
                rs.getString("finish_payload_sha256"),
                rs.getString("snapshot_contract_version"),
                DistanceFact.Status.valueOf(rs.getString("distance_status")),
                DistanceFact.Reason.valueOf(rs.getString("distance_reason")),
                rs.getObject("canonical_metres", Long.class)
        );
    }

    private Stored mapStored(ResultSet rs, int row) throws SQLException {
        return new Stored(
                rs.getLong("evaluation_id"), rs.getLong("owner_user_id"),
                rs.getLong("session_id"), rs.getLong("mission_id"),
                rs.getString("evaluator_version"), rs.getString("criteria_version"),
                rs.getString("criteria_sha256"), rs.getString("metric"),
                rs.getString("operator"), rs.getString("unit"),
                rs.getLong("target_metres"), rs.getLong("distance_snapshot_id"),
                rs.getShort("source_finish_schema_version"),
                rs.getString("source_finish_sha256"),
                rs.getString("distance_snapshot_contract_version"),
                DistanceFact.Status.valueOf(rs.getString("distance_status")),
                DistanceFact.Reason.valueOf(rs.getString("distance_reason")),
                rs.getObject("distance_metres", Long.class),
                DistanceMissionEvaluation.Outcome.valueOf(rs.getString("outcome")),
                DistanceMissionEvaluation.Reason.valueOf(rs.getString("outcome_reason")),
                rs.getBoolean("completion_applied")
        );
    }

    public record Source(
            long sessionId, long ownerUserId, long missionId, String missionStatus,
            String criteriaVersion, String criteriaSha256, String metric,
            String operator, String unit, long targetMetres, long snapshotId,
            short finishSchemaVersion, String finishSha256,
            String snapshotContractVersion, DistanceFact.Status distanceStatus,
            DistanceFact.Reason distanceReason, Long distanceMetres
    ) {
        DistanceFact fact() {
            return new DistanceFact(
                    DistanceFact.Source.ROUTE_DERIVED, DistanceFact.Unit.METRES,
                    distanceStatus, distanceMetres, distanceReason
            );
        }
    }

    public record Stored(
            long evaluationId, long ownerUserId, long sessionId, long missionId,
            String evaluatorVersion, String criteriaVersion, String criteriaSha256,
            String metric, String operator, String unit, long targetMetres,
            long snapshotId, short finishSchemaVersion, String finishSha256,
            String snapshotContractVersion, DistanceFact.Status distanceStatus,
            DistanceFact.Reason distanceReason, Long distanceMetres,
            DistanceMissionEvaluation.Outcome outcome,
            DistanceMissionEvaluation.Reason outcomeReason,
            boolean completionApplied
    ) {
        boolean sameDeterministicPayload(Source source, DistanceMissionEvaluation result) {
            return ownerUserId == source.ownerUserId()
                    && missionId == source.missionId()
                    && criteriaVersion.equals(source.criteriaVersion())
                    && criteriaSha256.equals(source.criteriaSha256())
                    && metric.equals(source.metric()) && operator.equals(source.operator())
                    && unit.equals(source.unit()) && targetMetres == source.targetMetres()
                    && snapshotId == source.snapshotId()
                    && finishSchemaVersion == source.finishSchemaVersion()
                    && finishSha256.equals(source.finishSha256())
                    && snapshotContractVersion.equals(source.snapshotContractVersion())
                    && distanceStatus == source.distanceStatus()
                    && distanceReason == source.distanceReason()
                    && java.util.Objects.equals(distanceMetres, source.distanceMetres())
                    && outcome == result.outcome() && outcomeReason == result.reason();
        }
    }

    public record Claim(long sessionId, long ownerUserId) {
    }
}
