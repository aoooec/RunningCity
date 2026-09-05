package com.runningcity.report.coaching.decision;

import com.runningcity.report.coaching.mission.CoachingMissionCriteria;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class CoachingProposalDecisionRepository {
    private final JdbcClient jdbc;

    public boolean lockOwner(long ownerUserId) {
        return jdbc.sql("SELECT user_id FROM users WHERE user_id = :ownerUserId FOR UPDATE")
                .param("ownerUserId", ownerUserId)
                .query(Long.class)
                .optional()
                .isPresent();
    }

    public Optional<OwnedProposal> findOwnedProposalForUpdate(
            long ownerUserId,
            long sessionId
    ) {
        return jdbc.sql("""
                SELECT result.job_id, result.input_id, result.result_kind,
                       (result.proposal->>'targetMetres')::bigint AS target_metres,
                       source.source_mission_id, source.source_status,
                       source.criteria_version AS source_criteria_version,
                       source.criteria_sha256 AS source_criteria_sha256,
                       source.metric AS source_metric,
                       source.operator AS source_operator,
                       source.unit AS source_unit,
                       source.target_metres AS source_target_metres
                FROM run_coaching_generation_result result
                JOIN ai_generation_job job
                  ON job.job_id = result.job_id
                 AND job.input_id = result.input_id
                 AND job.job_type = 'RUN_COACHING_V1'
                 AND job.state = 'SUCCEEDED'
                JOIN ai_generation_input input
                  ON input.input_id = result.input_id
                 AND input.user_id = job.user_id
                 AND input.session_id = job.session_id
                 AND input.input_kind = 'RUN_COACHING_V1'
                JOIN run_session session
                  ON session.session_id = job.session_id
                 AND session.user_id = job.user_id
                 AND session.coaching_generation_lane = 'COACHING_V1'
                LEFT JOIN run_coaching_input_mission_source source
                  ON source.input_id = input.input_id
                 AND source.owner_user_id = input.user_id
                 AND source.session_id = input.session_id
                WHERE job.user_id = :ownerUserId
                  AND job.session_id = :sessionId
                FOR UPDATE OF result
                """)
                .param("ownerUserId", ownerUserId)
                .param("sessionId", sessionId)
                .query((rs, row) -> new OwnedProposal(
                        rs.getLong("job_id"),
                        rs.getLong("input_id"),
                        rs.getString("result_kind"),
                        rs.getObject("target_metres", Long.class),
                        rs.getObject("source_mission_id", Long.class),
                        rs.getString("source_status"),
                        rs.getString("source_criteria_version"),
                        rs.getString("source_criteria_sha256"),
                        rs.getString("source_metric"),
                        rs.getString("source_operator"),
                        rs.getString("source_unit"),
                        rs.getObject("source_target_metres", Long.class)
                ))
                .optional();
    }

    public Optional<ExistingDecision> findDecision(long resultJobId) {
        return jdbc.sql("""
                SELECT decision_type, resulting_mission_id, decided_at
                FROM run_coaching_proposal_decision
                WHERE result_job_id = :resultJobId
                """)
                .param("resultJobId", resultJobId)
                .query((rs, row) -> new ExistingDecision(
                        CoachingProposalDecisionType.valueOf(rs.getString("decision_type")),
                        rs.getObject("resulting_mission_id", Long.class),
                        rs.getObject("decided_at", OffsetDateTime.class)
                ))
                .optional();
    }

    public Optional<Mission> findActive(long ownerUserId) {
        return jdbc.sql("""
                SELECT mission_id, status, criteria_version, criteria_sha256,
                       metric, operator, unit, target_metres
                FROM run_coaching_mission
                WHERE owner_user_id = :ownerUserId AND status = 'ACTIVE'
                FOR UPDATE
                """)
                .param("ownerUserId", ownerUserId)
                .query(this::mapMission)
                .optional();
    }

    public Optional<Mission> findMission(long ownerUserId, long missionId) {
        return jdbc.sql("""
                SELECT mission_id, status, criteria_version, criteria_sha256,
                       metric, operator, unit, target_metres
                FROM run_coaching_mission
                WHERE owner_user_id = :ownerUserId AND mission_id = :missionId
                FOR UPDATE
                """)
                .param("ownerUserId", ownerUserId)
                .param("missionId", missionId)
                .query(this::mapMission)
                .optional();
    }

    public void replace(long missionId) {
        int changed = jdbc.sql("""
                UPDATE run_coaching_mission
                SET status = 'REPLACED', terminal_at = clock_timestamp()
                WHERE mission_id = :missionId AND status = 'ACTIVE'
                """).param("missionId", missionId).update();
        if (changed != 1) {
            throw new IllegalStateException("active coaching mission replacement lost lock");
        }
    }

    public long insertMission(
            long ownerUserId,
            long resultJobId,
            long activationSessionId,
            Long sourceMissionId,
            CoachingProposalDecisionType activationKind,
            CoachingMissionCriteria criteria
    ) {
        return jdbc.sql("""
                INSERT INTO run_coaching_mission (
                    owner_user_id, activation_result_job_id, activation_session_id,
                    activation_origin, source_mission_id,
                    activation_kind, criteria_version, criteria_sha256,
                    metric, operator, unit, target_metres, status
                ) VALUES (
                    :ownerUserId, :resultJobId, :activationSessionId,
                    'PROPOSAL_DECISION', :sourceMissionId,
                    :activationKind, :criteriaVersion, :criteriaSha,
                    :metric, :operator, :unit, :targetMetres, 'ACTIVE'
                ) RETURNING mission_id
                """)
                .param("ownerUserId", ownerUserId)
                .param("resultJobId", resultJobId)
                .param("activationSessionId", activationSessionId)
                .param("sourceMissionId", sourceMissionId)
                .param("activationKind", activationKind.name())
                .param("criteriaVersion", criteria.version())
                .param("criteriaSha", criteria.sha256())
                .param("metric", criteria.metric())
                .param("operator", criteria.operator())
                .param("unit", criteria.unit())
                .param("targetMetres", criteria.targetMetres())
                .query(Long.class)
                .single();
    }

    public long insertReportOnlyMaintainedMission(
            long ownerUserId,
            long activationSessionId,
            long sourceMissionId,
            CoachingMissionCriteria criteria
    ) {
        return jdbc.sql("""
                INSERT INTO run_coaching_mission (
                    owner_user_id, activation_result_job_id, activation_session_id,
                    activation_origin, source_mission_id, activation_kind,
                    criteria_version, criteria_sha256, metric, operator, unit,
                    target_metres, status
                ) VALUES (
                    :ownerUserId, NULL, :activationSessionId,
                    'REPORT_ONLY_MAINTAIN', :sourceMissionId, 'MAINTAIN',
                    :criteriaVersion, :criteriaSha, :metric, :operator, :unit,
                    :targetMetres, 'ACTIVE'
                ) RETURNING mission_id
                """)
                .param("ownerUserId", ownerUserId)
                .param("activationSessionId", activationSessionId)
                .param("sourceMissionId", sourceMissionId)
                .param("criteriaVersion", criteria.version())
                .param("criteriaSha", criteria.sha256())
                .param("metric", criteria.metric())
                .param("operator", criteria.operator())
                .param("unit", criteria.unit())
                .param("targetMetres", criteria.targetMetres())
                .query(Long.class)
                .single();
    }

    public ExistingDecision insertDecision(
            OwnedProposal proposal,
            long ownerUserId,
            long sessionId,
            CoachingProposalDecisionType type,
            Long expectedActiveMissionId,
            Long resultingMissionId
    ) {
        return jdbc.sql("""
                INSERT INTO run_coaching_proposal_decision (
                    result_job_id, input_id, owner_user_id, session_id,
                    decision_type, expected_active_mission_id,
                    resulting_mission_id, profile_sync
                ) VALUES (
                    :resultJobId, :inputId, :ownerUserId, :sessionId,
                    :decisionType, :expectedActiveMissionId,
                    :resultingMissionId, 'NONE'
                )
                RETURNING decision_type, resulting_mission_id, decided_at
                """)
                .param("resultJobId", proposal.resultJobId())
                .param("inputId", proposal.inputId())
                .param("ownerUserId", ownerUserId)
                .param("sessionId", sessionId)
                .param("decisionType", type.name())
                .param("expectedActiveMissionId", expectedActiveMissionId)
                .param("resultingMissionId", resultingMissionId)
                .query((rs, row) -> new ExistingDecision(
                        CoachingProposalDecisionType.valueOf(rs.getString("decision_type")),
                        rs.getObject("resulting_mission_id", Long.class),
                        rs.getObject("decided_at", OffsetDateTime.class)
                ))
                .single();
    }

    public String missionStatus(Long missionId) {
        if (missionId == null) return null;
        return jdbc.sql("SELECT status FROM run_coaching_mission WHERE mission_id = :missionId")
                .param("missionId", missionId)
                .query(String.class)
                .single();
    }

    private Mission mapMission(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new Mission(
                rs.getLong("mission_id"),
                rs.getString("status"),
                new CoachingMissionCriteria(
                        rs.getString("criteria_version"),
                        rs.getString("criteria_sha256"),
                        rs.getString("metric"),
                        rs.getString("operator"),
                        rs.getString("unit"),
                        rs.getLong("target_metres")
                )
        );
    }

    public record OwnedProposal(
            long resultJobId,
            long inputId,
            String resultKind,
            Long targetMetres,
            Long sourceMissionId,
            String sourceStatus,
            String sourceCriteriaVersion,
            String sourceCriteriaSha256,
            String sourceMetric,
            String sourceOperator,
            String sourceUnit,
            Long sourceTargetMetres
    ) {
        public boolean hasSource() {
            return sourceMissionId != null;
        }

        public CoachingMissionCriteria sourceCriteria() {
            if (!hasSource()) return null;
            return new CoachingMissionCriteria(
                    sourceCriteriaVersion, sourceCriteriaSha256, sourceMetric,
                    sourceOperator, sourceUnit, sourceTargetMetres
            );
        }
    }

    public record Mission(long missionId, String status, CoachingMissionCriteria criteria) {
    }

    public record ExistingDecision(
            CoachingProposalDecisionType type,
            Long resultingMissionId,
            OffsetDateTime decidedAt
    ) {
    }
}
