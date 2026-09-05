package com.runningcity.report.coaching.decision;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class ReportOnlyMaintainRepository {
    private final JdbcClient jdbc;

    public Optional<RetainedAction> findAction(long resultJobId) {
        return jdbc.sql("""
                SELECT resulting_mission_id, maintained_at
                FROM run_coaching_report_only_maintain_action
                WHERE result_job_id = :resultJobId
                """)
                .param("resultJobId", resultJobId)
                .query((rs, row) -> new RetainedAction(
                        rs.getLong("resulting_mission_id"),
                        rs.getObject("maintained_at", OffsetDateTime.class)
                ))
                .optional();
    }

    public RetainedAction insert(
            CoachingProposalDecisionRepository.OwnedProposal result,
            long ownerUserId,
            long sessionId,
            long resultingMissionId
    ) {
        return jdbc.sql("""
                INSERT INTO run_coaching_report_only_maintain_action (
                    result_job_id, input_id, owner_user_id, session_id,
                    source_mission_id, resulting_mission_id
                ) VALUES (
                    :resultJobId, :inputId, :ownerUserId, :sessionId,
                    :sourceMissionId, :resultingMissionId
                )
                RETURNING resulting_mission_id, maintained_at
                """)
                .param("resultJobId", result.resultJobId())
                .param("inputId", result.inputId())
                .param("ownerUserId", ownerUserId)
                .param("sessionId", sessionId)
                .param("sourceMissionId", result.sourceMissionId())
                .param("resultingMissionId", resultingMissionId)
                .query((rs, row) -> new RetainedAction(
                        rs.getLong("resulting_mission_id"),
                        rs.getObject("maintained_at", OffsetDateTime.class)
                ))
                .single();
    }

    public record RetainedAction(long resultingMissionId, OffsetDateTime maintainedAt) {
    }
}
