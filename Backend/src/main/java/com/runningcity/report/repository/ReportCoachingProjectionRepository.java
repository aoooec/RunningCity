package com.runningcity.report.repository;

import com.runningcity.report.dto.ReportDetailResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Collection;
import java.util.List;
import java.util.Set;

@Repository
@RequiredArgsConstructor
public class ReportCoachingProjectionRepository {
    private static final String EVALUATOR_VERSION = "RCV2-MISSION-EVALUATOR-001";
    private final JdbcClient jdbc;

    public ReportDetailResponse.CoachingEvaluation findDetail(
            long ownerUserId,
            long sessionId
    ) {
        DetailProjection projection = jdbc.sql("""
                SELECT run.coaching_generation_lane,
                       run.coaching_mission_at_start_id,
                       evaluation.outcome,
                       evaluation.outcome_reason,
                       evaluation.target_metres,
                       evaluation.completion_applied
                FROM run_session run
                LEFT JOIN run_coaching_mission_evaluation evaluation
                  ON evaluation.session_id=run.session_id
                 AND evaluation.owner_user_id=run.user_id
                 AND evaluation.evaluator_version=:evaluatorVersion
                WHERE run.session_id=:sessionId
                  AND run.user_id=:ownerUserId
                  AND run.end_time IS NOT NULL
                """)
                .param("evaluatorVersion", EVALUATOR_VERSION)
                .param("sessionId", sessionId)
                .param("ownerUserId", ownerUserId)
                .query(this::mapDetail)
                .single();
        return projection.toPublicResponse();
    }

    public Set<Long> findCoachingCompletedSessionIds(
            long ownerUserId,
            Collection<Long> sessionIds
    ) {
        if (sessionIds.isEmpty()) return Set.of();
        List<Long> ids = jdbc.sql("""
                SELECT session_id
                FROM run_coaching_mission_evaluation
                WHERE owner_user_id=:ownerUserId
                  AND session_id IN (:sessionIds)
                  AND evaluator_version=:evaluatorVersion
                  AND completion_applied=true
                """)
                .param("ownerUserId", ownerUserId)
                .param("sessionIds", sessionIds)
                .param("evaluatorVersion", EVALUATOR_VERSION)
                .query(Long.class)
                .list();
        return Set.copyOf(ids);
    }

    private DetailProjection mapDetail(ResultSet rs, int row) throws SQLException {
        return new DetailProjection(
                "COACHING_V1".equals(rs.getString("coaching_generation_lane")),
                rs.getObject("coaching_mission_at_start_id", Long.class),
                rs.getString("outcome"),
                rs.getString("outcome_reason"),
                rs.getObject("target_metres", Long.class),
                rs.getObject("completion_applied", Boolean.class)
        );
    }

    record DetailProjection(
            boolean selected,
            Long missionAtStartId,
            String outcome,
            String reason,
            Long targetMetres,
            Boolean completionApplied
    ) {
        ReportDetailResponse.CoachingEvaluation toPublicResponse() {
            if (!selected) return null;
            if (missionAtStartId == null) {
                return new ReportDetailResponse.CoachingEvaluation(
                        "NOT_APPLICABLE", null, null, null, null
                );
            }
            if (outcome == null) {
                return new ReportDetailResponse.CoachingEvaluation(
                        "PENDING", null, null, null, null
                );
            }
            String completionStatus = switch (outcome) {
                case "MET" -> Boolean.TRUE.equals(completionApplied)
                        ? "COMPLETED_BY_THIS_RUN"
                        : "ALREADY_COMPLETED";
                case "NOT_MET", "UNVERIFIABLE" -> "MISSION_REMAINS_ACTIVE";
                default -> throw new IllegalStateException("Unexpected evaluation outcome");
            };
            return new ReportDetailResponse.CoachingEvaluation(
                    "EVALUATED", outcome, reason, targetMetres, completionStatus
            );
        }
    }
}
