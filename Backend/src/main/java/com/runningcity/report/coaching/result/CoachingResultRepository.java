package com.runningcity.report.coaching.result;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.runningcity.report.coaching.decision.CoachingProposalDecisionType;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class CoachingResultRepository {
    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() { };

    private final JdbcClient jdbc;
    private final ObjectMapper objectMapper;

    public Optional<CoachingResultResponse> findOwned(long ownerUserId, long sessionId) {
        return jdbc.sql(baseSelect() + """
                WHERE job.user_id = :ownerUserId
                  AND job.session_id = :sessionId
                """)
                .param("ownerUserId", ownerUserId)
                .param("sessionId", sessionId)
                .query(this::mapResult)
                .optional();
    }

    public List<UnseenCoachingResultResponse> findUnseen(long ownerUserId) {
        return jdbc.sql("""
                SELECT job.session_id, result.result_kind, result.created_at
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
                LEFT JOIN run_coaching_result_seen seen
                  ON seen.result_job_id = result.job_id
                 AND seen.input_id = result.input_id
                 AND seen.owner_user_id = job.user_id
                 AND seen.session_id = job.session_id
                WHERE job.user_id = :ownerUserId
                  AND seen.result_job_id IS NULL
                ORDER BY result.created_at, result.job_id
                """)
                .param("ownerUserId", ownerUserId)
                .query((rs, row) -> new UnseenCoachingResultResponse(
                        rs.getLong("session_id"),
                        rs.getString("result_kind"),
                        rs.getObject("created_at", OffsetDateTime.class)
                ))
                .list();
    }

    public boolean existsOwned(long ownerUserId, long sessionId) {
        return jdbc.sql("""
                SELECT EXISTS (
                    SELECT 1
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
                    WHERE job.user_id = :ownerUserId
                      AND job.session_id = :sessionId
                )
                """)
                .param("ownerUserId", ownerUserId)
                .param("sessionId", sessionId)
                .query(Boolean.class)
                .single();
    }

    private String baseSelect() {
        return """
                SELECT job.session_id, result.result_kind, result.report_text,
                       result.report_evidence_refs::text AS report_evidence_refs,
                       result.proposal::text AS proposal, result.report_only_reason,
                       result.created_at,
                       decision.decision_type, decision.resulting_mission_id,
                       decision.decided_at,
                       report_maintain.resulting_mission_id AS maintained_mission_id,
                       report_maintain.maintained_at,
                       seen.result_job_id IS NOT NULL AS seen,
                       CASE
                           WHEN decision.result_job_id IS NOT NULL
                             OR report_maintain.result_job_id IS NOT NULL THEN false
                           WHEN source.source_status = 'ACTIVE' THEN
                               source_mission.status = 'ACTIVE'
                           WHEN source.source_status = 'COMPLETED' THEN
                               source_mission.status = 'COMPLETED'
                               AND active.mission_id IS NULL
                           ELSE false
                       END AS maintain_allowed,
                       result.result_kind = 'PROPOSAL'
                           AND decision.result_job_id IS NULL
                           AND source.source_mission_id IS NULL AS reject_allowed,
                       CASE
                           WHEN result.result_kind = 'PROPOSAL'
                            AND decision.result_job_id IS NULL
                            AND source.source_status = 'ACTIVE'
                            AND source_mission.status = 'ACTIVE'
                           THEN source_mission.mission_id
                           ELSE NULL
                       END AS expected_active_mission_id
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
                LEFT JOIN run_coaching_mission source_mission
                  ON source_mission.mission_id = source.source_mission_id
                 AND source_mission.owner_user_id = source.owner_user_id
                LEFT JOIN run_coaching_mission active
                  ON active.owner_user_id = job.user_id
                 AND active.status = 'ACTIVE'
                LEFT JOIN run_coaching_proposal_decision decision
                  ON decision.result_job_id = result.job_id
                 AND decision.input_id = result.input_id
                 AND decision.owner_user_id = job.user_id
                 AND decision.session_id = job.session_id
                LEFT JOIN run_coaching_report_only_maintain_action report_maintain
                  ON report_maintain.result_job_id = result.job_id
                 AND report_maintain.input_id = result.input_id
                 AND report_maintain.owner_user_id = job.user_id
                 AND report_maintain.session_id = job.session_id
                LEFT JOIN run_coaching_result_seen seen
                  ON seen.result_job_id = result.job_id
                 AND seen.input_id = result.input_id
                 AND seen.owner_user_id = job.user_id
                 AND seen.session_id = job.session_id
                """;
    }

    private CoachingResultResponse mapResult(ResultSet rs, int row) throws SQLException {
        try {
            List<String> reportEvidence = objectMapper.readValue(
                    rs.getString("report_evidence_refs"), STRING_LIST
            );
            String proposalJson = rs.getString("proposal");
            CoachingResultResponse.Proposal proposal = proposalJson == null
                    ? null : proposal(objectMapper.readTree(proposalJson));
            String decisionType = rs.getString("decision_type");
            CoachingResultResponse.Decision decision = decisionType == null ? null
                    : new CoachingResultResponse.Decision(
                            CoachingProposalDecisionType.valueOf(decisionType),
                            "ACCEPT".equals(decisionType) ? "ACCEPTED" : "REJECTED",
                            rs.getObject("resulting_mission_id", Long.class),
                            rs.getObject("decided_at", OffsetDateTime.class)
                    );
            Long maintainedMissionId = rs.getObject("maintained_mission_id", Long.class);
            CoachingResultResponse.MaintainAction maintainAction = maintainedMissionId == null
                    ? null : new CoachingResultResponse.MaintainAction(
                            maintainedMissionId,
                            rs.getObject("maintained_at", OffsetDateTime.class)
                    );
            return new CoachingResultResponse(
                    rs.getLong("session_id"),
                    rs.getString("result_kind"),
                    new CoachingResultResponse.Report(rs.getString("report_text"), reportEvidence),
                    proposal,
                    rs.getString("report_only_reason"),
                    decision,
                    maintainAction,
                    rs.getBoolean("maintain_allowed"),
                    rs.getBoolean("reject_allowed"),
                    rs.getObject("expected_active_mission_id", Long.class),
                    rs.getBoolean("seen"),
                    rs.getObject("created_at", OffsetDateTime.class)
            );
        } catch (JsonProcessingException invalidStoredResult) {
            throw new SQLException("stored coaching result is invalid", invalidStoredResult);
        }
    }

    private CoachingResultResponse.Proposal proposal(JsonNode value) {
        return new CoachingResultResponse.Proposal(
                value.path("metric").asText(),
                value.path("operator").asText(),
                value.path("unit").asText(),
                value.path("targetMetres").asLong(),
                value.path("reason").asText(),
                objectMapper.convertValue(value.path("evidenceRefs"), STRING_LIST)
        );
    }
}
