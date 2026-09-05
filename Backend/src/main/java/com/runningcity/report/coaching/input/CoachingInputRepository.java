package com.runningcity.report.coaching.input;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class CoachingInputRepository {
    static final String DISTANCE_CONTRACT = "RCV2-DISTANCE-SNAPSHOT-001";
    static final String READINESS_CONTRACT = "RCV2-COACHING-READINESS-001";

    private final JdbcClient jdbc;

    public Optional<CurrentSource> lockCurrentSource(long sourceSetId) {
        return jdbc.sql("""
                SELECT source_set.source_set_id, source_set.owner_user_id,
                       source_set.session_id,
                       source_set.source_finish_schema_version,
                       source_set.source_finish_sha256,
                       source_set.distance_snapshot_id,
                       source_set.distance_snapshot_contract_version,
                       source_set.reflection_terminal_reason,
                       source_set.reflection_terminal_at,
                       source_set.terminal_reflection_version_no,
                       source_set.terminal_reflection_updated_at,
                       source_set.readiness_contract_version,
                       run.start_time,
                       snapshot.status, snapshot.reason, snapshot.canonical_metres,
                       reflection.perceived_effort, reflection.satisfaction
                FROM coaching_generation_source_set source_set
                JOIN run_session run
                  ON run.session_id = source_set.session_id
                 AND run.user_id = source_set.owner_user_id
                 AND run.finish_payload_schema_version =
                     source_set.source_finish_schema_version
                 AND run.finish_payload_sha256 = source_set.source_finish_sha256
                 AND run.reflection_terminal_reason =
                     source_set.reflection_terminal_reason
                 AND run.reflection_terminal_at = source_set.reflection_terminal_at
                JOIN distance_snapshot_contract_activation activation
                  ON activation.snapshot_contract_version = :distanceContract
                 AND run.updated_at >= activation.activated_at
                JOIN run_distance_analysis_snapshot snapshot
                  ON snapshot.analysis_snapshot_id = source_set.distance_snapshot_id
                 AND snapshot.source_session_id = source_set.session_id
                 AND snapshot.owner_user_id = source_set.owner_user_id
                 AND snapshot.source_finish_schema_version =
                     source_set.source_finish_schema_version
                 AND snapshot.source_finish_sha256 = source_set.source_finish_sha256
                 AND snapshot.snapshot_contract_version =
                     source_set.distance_snapshot_contract_version
                LEFT JOIN run_reflection_version reflection
                  ON source_set.reflection_terminal_reason = 'SUBMITTED'
                 AND reflection.session_id = source_set.session_id
                 AND reflection.version_no = source_set.terminal_reflection_version_no
                 AND reflection.updated_at = source_set.terminal_reflection_updated_at
                WHERE source_set.source_set_id = :sourceSetId
                  AND source_set.readiness_contract_version = :readinessContract
                  AND run.start_time IS NOT NULL
                FOR UPDATE OF source_set SKIP LOCKED
                """)
                .param("sourceSetId", sourceSetId)
                .param("distanceContract", DISTANCE_CONTRACT)
                .param("readinessContract", READINESS_CONTRACT)
                .query(this::mapCurrentSource)
                .optional();
    }

    public Optional<Long> claimNextMissingSourceSet() {
        return jdbc.sql("""
                SELECT source_set.source_set_id
                FROM coaching_generation_source_set source_set
                WHERE source_set.readiness_contract_version = :readinessContract
                  AND (
                      NOT EXISTS (
                          SELECT 1 FROM ai_generation_input input
                          WHERE input.session_id = source_set.session_id
                            AND input.input_kind = 'RUN_COACHING_V1'
                      )
                      OR (
                          EXISTS (
                              SELECT 1 FROM run_session session
                              WHERE session.session_id = source_set.session_id
                                AND session.user_id = source_set.owner_user_id
                                AND session.coaching_generation_lane = 'COACHING_V1'
                          )
                          AND NOT EXISTS (
                              SELECT 1 FROM ai_generation_job job
                              WHERE job.session_id = source_set.session_id
                                AND job.job_type = 'RUN_COACHING_V1'
                          )
                      )
                  )
                ORDER BY source_set.ready_at, source_set.source_set_id
                LIMIT 1
                FOR UPDATE OF source_set SKIP LOCKED
                """)
                .param("readinessContract", READINESS_CONTRACT)
                .query(Long.class)
                .optional();
    }

    public AnchorResolution resolveIncreaseAnchor(CurrentSource current) {
        Boolean incomplete = jdbc.sql("""
                SELECT EXISTS (
                    SELECT 1
                    FROM distance_snapshot_contract_activation activation
                    JOIN run_session candidate
                      ON candidate.user_id = :ownerUserId
                     AND candidate.updated_at >= activation.activated_at
                    WHERE activation.snapshot_contract_version = :distanceContract
                      AND candidate.session_id <> :currentSessionId
                      AND candidate.type = 'NORMAL'
                      AND candidate.device_type = 'PHONE'
                      AND candidate.end_time IS NOT NULL
                      AND candidate.finish_payload_schema_version = 1
                      AND candidate.finish_payload_sha256 IS NOT NULL
                      AND candidate.start_time >= :windowStart
                      AND candidate.start_time < :currentStart
                      AND NOT EXISTS (
                          SELECT 1
                          FROM run_distance_analysis_snapshot snapshot
                          WHERE snapshot.source_session_id = candidate.session_id
                            AND snapshot.owner_user_id = candidate.user_id
                            AND snapshot.source_finish_schema_version =
                                candidate.finish_payload_schema_version
                            AND snapshot.source_finish_sha256 =
                                candidate.finish_payload_sha256
                            AND snapshot.snapshot_contract_version =
                                activation.snapshot_contract_version
                      )
                )
                """)
                .param("ownerUserId", current.ownerUserId())
                .param("currentSessionId", current.sessionId())
                .param("windowStart", offset(current.runStartedAt().minusSeconds(30L * 24 * 60 * 60)))
                .param("currentStart", offset(current.runStartedAt()))
                .param("distanceContract", DISTANCE_CONTRACT)
                .query(Boolean.class)
                .single();
        if (Boolean.TRUE.equals(incomplete)) {
            return AnchorResolution.incomplete();
        }

        Optional<AnchorSource> anchor = jdbc.sql("""
                SELECT candidate.session_id, candidate.start_time,
                       candidate.finish_payload_schema_version,
                       candidate.finish_payload_sha256,
                       snapshot.analysis_snapshot_id,
                       snapshot.snapshot_contract_version,
                       snapshot.canonical_metres
                FROM distance_snapshot_contract_activation activation
                JOIN run_session candidate
                  ON candidate.user_id = :ownerUserId
                 AND candidate.updated_at >= activation.activated_at
                JOIN run_distance_analysis_snapshot snapshot
                  ON snapshot.source_session_id = candidate.session_id
                 AND snapshot.owner_user_id = candidate.user_id
                 AND snapshot.source_finish_schema_version =
                     candidate.finish_payload_schema_version
                 AND snapshot.source_finish_sha256 = candidate.finish_payload_sha256
                 AND snapshot.snapshot_contract_version = activation.snapshot_contract_version
                WHERE activation.snapshot_contract_version = :distanceContract
                  AND candidate.session_id <> :currentSessionId
                  AND candidate.type = 'NORMAL'
                  AND candidate.device_type = 'PHONE'
                  AND candidate.end_time IS NOT NULL
                  AND candidate.finish_payload_schema_version = 1
                  AND candidate.finish_payload_sha256 IS NOT NULL
                  AND candidate.start_time >= :windowStart
                  AND candidate.start_time < :currentStart
                  AND snapshot.status = 'AVAILABLE'
                  AND snapshot.canonical_metres IS NOT NULL
                ORDER BY snapshot.canonical_metres DESC,
                         candidate.start_time DESC,
                         candidate.session_id DESC
                LIMIT 1
                """)
                .param("ownerUserId", current.ownerUserId())
                .param("currentSessionId", current.sessionId())
                .param("windowStart", offset(current.runStartedAt().minusSeconds(30L * 24 * 60 * 60)))
                .param("currentStart", offset(current.runStartedAt()))
                .param("distanceContract", DISTANCE_CONTRACT)
                .query(this::mapAnchorSource)
                .optional();
        return anchor.map(AnchorResolution::selected).orElseGet(AnchorResolution::noneInWindow);
    }

    public long insertOrFind(
            RunCoachingInputV1 input,
            RunCoachingInputCanonicalizer.CanonicalInput canonical
    ) {
        Optional<Long> inserted = jdbc.sql("""
                INSERT INTO ai_generation_input (
                    user_id, session_id, input_kind, schema_version,
                    canonical_payload, canonical_sha256, canonical_payload_text,
                    current_source_set_id, current_run_started_at,
                    current_source_finish_schema_version, current_source_finish_sha256,
                    current_distance_snapshot_id,
                    current_distance_snapshot_contract_version,
                    current_distance_status, current_distance_reason,
                    current_distance_metres, current_reflection_terminal_reason,
                    current_reflection_terminal_at, current_reflection_version_no,
                    current_reflection_updated_at, current_perceived_effort,
                    current_satisfaction, current_readiness_contract_version,
                    prior_anchor_state, prior_anchor_source_session_id,
                    prior_anchor_run_started_at,
                    prior_anchor_source_finish_schema_version,
                    prior_anchor_source_finish_sha256,
                    prior_anchor_distance_snapshot_id,
                    prior_anchor_distance_snapshot_contract_version,
                    prior_anchor_distance_metres, envelope_policy_version,
                    envelope_decision_kind, envelope_direction, envelope_metric,
                    envelope_unit, envelope_operator, envelope_target_grid_metres,
                    envelope_lower_bound_metres, envelope_upper_bound_metres,
                    envelope_no_proposal_reason, profile_goal_state
                ) VALUES (
                    :ownerUserId, :sessionId, 'RUN_COACHING_V1', 1,
                    CAST(:canonicalText AS jsonb), :sha, :canonicalText,
                    :sourceSetId, :runStartedAt, :finishSchemaVersion, :finishSha,
                    :snapshotId, :snapshotContract, :distanceStatus, :distanceReason,
                    :distanceMetres, :terminalReason, :terminalAt, :reflectionVersion,
                    :reflectionUpdatedAt, :effort, :satisfaction, :readinessContract,
                    :anchorState, :anchorSessionId, :anchorRunStartedAt,
                    :anchorFinishSchemaVersion, :anchorFinishSha, :anchorSnapshotId,
                    :anchorSnapshotContract, :anchorMetres, :envelopePolicyVersion,
                    :envelopeDecisionKind, :envelopeDirection, :envelopeMetric,
                    :envelopeUnit, :envelopeOperator, :envelopeTargetGrid,
                    :envelopeLower, :envelopeUpper, :envelopeReason, :profileGoalState
                ) ON CONFLICT (session_id, input_kind) DO NOTHING
                RETURNING input_id
                """)
                .param("ownerUserId", input.ownerUserId())
                .param("sessionId", input.sourceSessionId())
                .param("canonicalText", canonical.text())
                .param("sha", canonical.sha256())
                .param("sourceSetId", input.sourceSetId())
                .param("runStartedAt", offset(input.runStartedAt()))
                .param("finishSchemaVersion", input.sourceFinishSchemaVersion())
                .param("finishSha", input.sourceFinishSha256())
                .param("snapshotId", input.distanceSnapshotId())
                .param("snapshotContract", input.distanceSnapshotContractVersion())
                .param("distanceStatus", input.distanceStatus().name())
                .param("distanceReason", input.distanceReason())
                .param("distanceMetres", input.distanceMetres())
                .param("terminalReason", input.reflection().terminalReason())
                .param("terminalAt", offset(input.reflection().terminalAt()))
                .param("reflectionVersion", input.reflection().versionNo())
                .param("reflectionUpdatedAt", offset(input.reflection().updatedAt()))
                .param("effort", input.reflection().perceivedEffort())
                .param("satisfaction", input.reflection().satisfaction())
                .param("readinessContract", input.readinessContractVersion())
                .param("anchorState", input.anchor().state().name())
                .param("anchorSessionId", input.anchor().sourceSessionId())
                .param("anchorRunStartedAt", offset(input.anchor().runStartedAt()))
                .param("anchorFinishSchemaVersion", input.anchor().sourceFinishSchemaVersion())
                .param("anchorFinishSha", input.anchor().sourceFinishSha256())
                .param("anchorSnapshotId", input.anchor().distanceSnapshotId())
                .param("anchorSnapshotContract", input.anchor().distanceSnapshotContractVersion())
                .param("anchorMetres", input.anchor().distanceMetres())
                .param("envelopePolicyVersion", input.envelope().policyVersion())
                .param("envelopeDecisionKind", input.envelope().decisionKind().name())
                .param("envelopeDirection", input.envelope().direction().name())
                .param("envelopeMetric", input.envelope().metric().name())
                .param("envelopeUnit", input.envelope().unit().name())
                .param("envelopeOperator", input.envelope().operator().name())
                .param("envelopeTargetGrid", input.envelope().targetGridMetres())
                .param("envelopeLower", input.envelope().inclusiveLowerBoundMetres())
                .param("envelopeUpper", input.envelope().inclusiveUpperBoundMetres())
                .param("envelopeReason", input.envelope().noProposalReason() == null
                        ? null : input.envelope().noProposalReason().name())
                .param("profileGoalState", RunCoachingInputV1.PROFILE_GOAL_STATE)
                .query(Long.class)
                .optional();
        if (inserted.isPresent()) {
            long inputId = inserted.orElseThrow();
            freezeMissionSource(inputId, input.ownerUserId(), input.sourceSessionId(),
                    input.runStartedAt());
            return inputId;
        }
        ExistingInput existing = jdbc.sql("""
                SELECT input_id, canonical_payload_text, canonical_sha256,
                       current_source_set_id, prior_anchor_distance_snapshot_id,
                       prior_anchor_distance_metres
                FROM ai_generation_input
                WHERE session_id = :sessionId AND input_kind = 'RUN_COACHING_V1'
                """)
                .param("sessionId", input.sourceSessionId())
                .query((rs, row) -> new ExistingInput(
                        rs.getLong("input_id"), rs.getString("canonical_payload_text"),
                        rs.getString("canonical_sha256"), rs.getLong("current_source_set_id"),
                        rs.getObject("prior_anchor_distance_snapshot_id", Long.class),
                        rs.getObject("prior_anchor_distance_metres", Long.class)
                ))
                .optional()
                .orElseThrow(() -> new CoachingInputFreezeException("conflict row not visible"));
        if (!canonical.text().equals(existing.canonicalText())
                || !canonical.sha256().equals(existing.sha256())
                || input.sourceSetId() != existing.sourceSetId()
                || !java.util.Objects.equals(input.anchor().distanceSnapshotId(), existing.anchorSnapshotId())
                || !java.util.Objects.equals(input.anchor().distanceMetres(), existing.anchorMetres())) {
            throw new CoachingInputFreezeException("immutable coaching input conflict");
        }
        return existing.inputId();
    }

    private void freezeMissionSource(
            long inputId,
            long ownerUserId,
            long sessionId,
            Instant runStartedAt
    ) {
        jdbc.sql("""
                WITH eligible AS (
                    SELECT mission.mission_id, mission.status,
                           mission.criteria_version, mission.criteria_sha256,
                           mission.metric, mission.operator, mission.unit,
                           mission.target_metres
                    FROM run_coaching_mission mission
                    WHERE mission.owner_user_id = :ownerUserId
                      AND (
                          (mission.status = 'COMPLETED'
                           AND mission.completed_by_session_id = :sessionId)
                          OR
                          (mission.status = 'ACTIVE'
                           AND mission.activated_at <= :runStartedAt)
                      )
                    ORDER BY (mission.completed_by_session_id = :sessionId) DESC,
                             mission.activated_at DESC, mission.mission_id DESC
                    LIMIT 1
                )
                INSERT INTO run_coaching_input_mission_source (
                    input_id, owner_user_id, session_id, source_mission_id,
                    source_status, criteria_version, criteria_sha256,
                    metric, operator, unit, target_metres
                )
                SELECT :inputId, :ownerUserId, :sessionId, eligible.mission_id,
                       eligible.status, eligible.criteria_version,
                       eligible.criteria_sha256, eligible.metric,
                       eligible.operator, eligible.unit, eligible.target_metres
                FROM eligible
                ON CONFLICT (input_id) DO NOTHING
                """)
                .param("inputId", inputId)
                .param("ownerUserId", ownerUserId)
                .param("sessionId", sessionId)
                .param("runStartedAt", offset(runStartedAt))
                .update();
    }

    private CurrentSource mapCurrentSource(ResultSet rs, int rowNumber) throws SQLException {
        return new CurrentSource(
                rs.getLong("source_set_id"), rs.getLong("owner_user_id"), rs.getLong("session_id"),
                rs.getObject("start_time", OffsetDateTime.class).toInstant(),
                rs.getShort("source_finish_schema_version"), rs.getString("source_finish_sha256"),
                rs.getLong("distance_snapshot_id"), rs.getString("distance_snapshot_contract_version"),
                RunCoachingInputV1.DistanceStatus.valueOf(rs.getString("status")),
                rs.getString("reason"), rs.getObject("canonical_metres", Long.class),
                rs.getString("readiness_contract_version"), rs.getString("reflection_terminal_reason"),
                rs.getObject("reflection_terminal_at", OffsetDateTime.class).toInstant(),
                rs.getObject("terminal_reflection_version_no", Integer.class),
                instant(rs, "terminal_reflection_updated_at"),
                rs.getObject("perceived_effort", Integer.class), rs.getObject("satisfaction", Integer.class)
        );
    }

    private AnchorSource mapAnchorSource(ResultSet rs, int rowNumber) throws SQLException {
        return new AnchorSource(
                rs.getLong("session_id"), rs.getObject("start_time", OffsetDateTime.class).toInstant(),
                rs.getShort("finish_payload_schema_version"), rs.getString("finish_payload_sha256"),
                rs.getLong("analysis_snapshot_id"), rs.getString("snapshot_contract_version"),
                rs.getLong("canonical_metres")
        );
    }

    private static OffsetDateTime offset(Instant value) {
        return value == null ? null : value.atOffset(java.time.ZoneOffset.UTC);
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    public record CurrentSource(long sourceSetId, long ownerUserId, long sessionId,
                                Instant runStartedAt, short finishSchemaVersion,
                                String finishSha256, long snapshotId,
                                String snapshotContractVersion,
                                RunCoachingInputV1.DistanceStatus distanceStatus,
                                String distanceReason, Long distanceMetres,
                                String readinessContractVersion, String terminalReason,
                                Instant terminalAt, Integer reflectionVersionNo,
                                Instant reflectionUpdatedAt, Integer perceivedEffort,
                                Integer satisfaction) {
    }

    public record AnchorSource(long sessionId, Instant runStartedAt, short finishSchemaVersion,
                               String finishSha256, long snapshotId,
                               String snapshotContractVersion, long metres) {
    }

    public record AnchorResolution(boolean complete, AnchorSource selected) {
        static AnchorResolution incomplete() { return new AnchorResolution(false, null); }
        static AnchorResolution noneInWindow() { return new AnchorResolution(true, null); }
        static AnchorResolution selected(AnchorSource source) { return new AnchorResolution(true, source); }
    }

    private record ExistingInput(long inputId, String canonicalText, String sha256,
                                 long sourceSetId, Long anchorSnapshotId, Long anchorMetres) {
    }
}
