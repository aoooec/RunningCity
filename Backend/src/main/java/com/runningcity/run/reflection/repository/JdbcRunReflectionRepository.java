package com.runningcity.run.reflection.repository;

import com.runningcity.run.reflection.domain.ReflectionState;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

@Repository
@RequiredArgsConstructor
public class JdbcRunReflectionRepository {
    private final JdbcClient jdbc;

    public boolean startWaitFromFinishTimestamp(long sessionId) {
        return jdbc.sql("""
                WITH eligible AS MATERIALIZED (
                    SELECT
                        rs.session_id,
                        rs.updated_at AS finish_accepted_at
                    FROM run_session rs
                    WHERE rs.session_id = :sessionId
                      AND rs.type = 'NORMAL'
                      AND rs.device_type = 'PHONE'
                      AND rs.end_time IS NOT NULL
                      AND rs.finish_payload_schema_version = 1
                      AND rs.finish_payload_sha256 IS NOT NULL
                      AND rs.reflection_wait_started_at IS NULL
                    FOR UPDATE SKIP LOCKED
                )
                UPDATE run_session rs
                SET reflection_wait_started_at = eligible.finish_accepted_at,
                    reflection_deadline_at =
                        eligible.finish_accepted_at + INTERVAL '30 minutes'
                FROM eligible
                WHERE rs.session_id = eligible.session_id
                RETURNING rs.session_id
                """)
                .param("sessionId", sessionId)
                .query(Long.class)
                .optional()
                .isPresent();
    }

    public Optional<ReflectionView> findOwned(long authenticatedUserId, long sessionId) {
        return jdbc.sql("""
                SELECT
                    rs.session_id,
                    rs.type,
                    rs.device_type,
                    rs.finish_payload_schema_version,
                    rs.finish_payload_sha256,
                    rs.reflection_wait_started_at,
                    rs.reflection_deadline_at,
                    rs.reflection_terminal_reason,
                    rs.reflection_terminal_at,
                    first_version.updated_at AS first_submitted_at,
                    latest.version_no,
                    latest.perceived_effort,
                    latest.satisfaction,
                    latest.note,
                    latest.updated_at AS version_updated_at
                FROM run_session rs
                LEFT JOIN run_reflection_version first_version
                  ON first_version.session_id = rs.session_id
                 AND first_version.version_no = 1
                LEFT JOIN LATERAL (
                    SELECT version_no, perceived_effort, satisfaction, note, updated_at
                    FROM run_reflection_version version
                    WHERE version.session_id = rs.session_id
                    ORDER BY version.version_no DESC
                    LIMIT 1
                ) latest ON TRUE
                WHERE rs.session_id = :sessionId
                  AND rs.user_id = :authenticatedUserId
                  AND rs.end_time IS NOT NULL
                """)
                .param("sessionId", sessionId)
                .param("authenticatedUserId", authenticatedUserId)
                .query(this::mapView)
                .optional();
    }

    public Optional<Lifecycle> findLifecycle(long sessionId) {
        return jdbc.sql("""
                SELECT
                    session_id,
                    type,
                    device_type,
                    finish_payload_schema_version,
                    finish_payload_sha256,
                    reflection_wait_started_at,
                    reflection_deadline_at,
                    reflection_terminal_reason,
                    reflection_terminal_at
                FROM run_session
                WHERE session_id = :sessionId
                  AND end_time IS NOT NULL
                """)
                .param("sessionId", sessionId)
                .query(this::mapLifecycle)
                .optional();
    }

    public Optional<Lifecycle> lockEligibleFinalized(long sessionId) {
        return jdbc.sql("""
                SELECT
                    session_id,
                    type,
                    device_type,
                    finish_payload_schema_version,
                    finish_payload_sha256,
                    reflection_wait_started_at,
                    reflection_deadline_at,
                    reflection_terminal_reason,
                    reflection_terminal_at
                FROM run_session
                WHERE session_id = :sessionId
                  AND type = 'NORMAL'
                  AND device_type = 'PHONE'
                  AND end_time IS NOT NULL
                  AND finish_payload_schema_version = 1
                  AND finish_payload_sha256 IS NOT NULL
                FOR UPDATE
                """)
                .param("sessionId", sessionId)
                .query(this::mapLifecycle)
                .optional();
    }

    public Instant databaseClock() {
        OffsetDateTime value = jdbc.sql("SELECT clock_timestamp()")
                .query(OffsetDateTime.class)
                .single();
        return value.toInstant();
    }

    public Optional<StoredVersion> findByCommand(
            long authenticatedUserId,
            long sessionId,
            UUID commandId
    ) {
        return jdbc.sql("""
                SELECT
                    version.version_no,
                    version.command_id,
                    version.perceived_effort,
                    version.satisfaction,
                    version.note,
                    version.updated_at
                FROM run_session session
                JOIN run_reflection_version version
                  ON version.session_id = session.session_id
                WHERE session.session_id = :sessionId
                  AND session.user_id = :authenticatedUserId
                  AND session.type = 'NORMAL'
                  AND session.device_type = 'PHONE'
                  AND session.end_time IS NOT NULL
                  AND session.finish_payload_schema_version = 1
                  AND session.finish_payload_sha256 IS NOT NULL
                  AND version.command_id = :commandId
                """)
                .param("sessionId", sessionId)
                .param("authenticatedUserId", authenticatedUserId)
                .param("commandId", commandId)
                .query(this::mapVersion)
                .optional();
    }

    public Optional<Integer> nextVersion(long authenticatedUserId, long sessionId) {
        return jdbc.sql("""
                SELECT COALESCE(MAX(version.version_no), 0) + 1 AS next_version
                FROM run_session session
                LEFT JOIN run_reflection_version version
                  ON version.session_id = session.session_id
                WHERE session.session_id = :sessionId
                  AND session.user_id = :authenticatedUserId
                  AND session.type = 'NORMAL'
                  AND session.device_type = 'PHONE'
                  AND session.end_time IS NOT NULL
                  AND session.finish_payload_schema_version = 1
                  AND session.finish_payload_sha256 IS NOT NULL
                GROUP BY session.session_id
                """)
                .param("sessionId", sessionId)
                .param("authenticatedUserId", authenticatedUserId)
                .query(Integer.class)
                .optional();
    }

    public void insertVersion(
            long sessionId,
            int version,
            UUID commandId,
            int perceivedEffort,
            int satisfaction,
            String note,
            Instant decisionTime
    ) {
        jdbc.sql("""
                INSERT INTO run_reflection_version (
                    session_id, version_no, command_id, perceived_effort,
                    satisfaction, note, updated_at
                ) VALUES (
                    :sessionId, :version, :commandId, :perceivedEffort,
                    :satisfaction, :note, :updatedAt
                )
                """)
                .param("sessionId", sessionId)
                .param("version", version)
                .param("commandId", commandId)
                .param("perceivedEffort", perceivedEffort)
                .param("satisfaction", satisfaction)
                .param("note", note)
                .param("updatedAt", OffsetDateTime.ofInstant(decisionTime, ZoneOffset.UTC))
                .update();
    }

    public void markSubmitted(long sessionId, Instant decisionTime) {
        int updated = terminalUpdate(sessionId, ReflectionState.SUBMITTED, decisionTime);
        requireOne(updated, "submit");
    }

    public void markSkipped(long sessionId, Instant decisionTime) {
        int updated = terminalUpdate(sessionId, ReflectionState.SKIPPED_BY_USER, decisionTime);
        requireOne(updated, "skip");
    }

    public void markTimedOut(long sessionId, Instant decisionTime) {
        int updated = terminalUpdate(sessionId, ReflectionState.TIMED_OUT, decisionTime);
        requireOne(updated, "timeout");
    }

    private int terminalUpdate(long sessionId, ReflectionState reason, Instant decisionTime) {
        return jdbc.sql("""
                UPDATE run_session
                SET reflection_terminal_reason = :reason,
                    reflection_terminal_at = :terminalAt
                WHERE session_id = :sessionId
                  AND reflection_terminal_reason IS NULL
                """)
                .param("reason", reason.name())
                .param("terminalAt", OffsetDateTime.ofInstant(decisionTime, ZoneOffset.UTC))
                .param("sessionId", sessionId)
                .update();
    }

    private void requireOne(int updated, String operation) {
        if (updated != 1) {
            throw new IllegalStateException("reflection " + operation + " transition was lost");
        }
    }

    private ReflectionView mapView(ResultSet rs, int rowNumber) throws SQLException {
        Lifecycle lifecycle = mapLifecycle(rs, rowNumber);
        Integer version = rs.getObject("version_no", Integer.class);
        StoredVersion latest = version == null ? null : new StoredVersion(
                version,
                null,
                rs.getInt("perceived_effort"),
                rs.getInt("satisfaction"),
                rs.getString("note"),
                instant(rs, "version_updated_at")
        );
        return new ReflectionView(lifecycle, instant(rs, "first_submitted_at"), latest);
    }

    private Lifecycle mapLifecycle(ResultSet rs, int rowNumber) throws SQLException {
        String reason = rs.getString("reflection_terminal_reason");
        return new Lifecycle(
                rs.getLong("session_id"),
                "NORMAL".equals(rs.getString("type"))
                        && "PHONE".equals(rs.getString("device_type"))
                        && rs.getObject("finish_payload_schema_version", Short.class) != null
                        && rs.getShort("finish_payload_schema_version") == 1
                        && rs.getString("finish_payload_sha256") != null,
                instant(rs, "reflection_wait_started_at"),
                instant(rs, "reflection_deadline_at"),
                reason == null ? null : ReflectionState.valueOf(reason),
                instant(rs, "reflection_terminal_at")
        );
    }

    private StoredVersion mapVersion(ResultSet rs, int rowNumber) throws SQLException {
        return new StoredVersion(
                rs.getInt("version_no"),
                rs.getObject("command_id", UUID.class),
                rs.getInt("perceived_effort"),
                rs.getInt("satisfaction"),
                rs.getString("note"),
                instant(rs, "updated_at")
        );
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    public record Lifecycle(
            long sessionId,
            boolean eligible,
            Instant waitStartedAt,
            Instant deadlineAt,
            ReflectionState terminalReason,
            Instant terminalAt
    ) {
        public boolean initialized() {
            return waitStartedAt != null && deadlineAt != null;
        }
    }

    public record StoredVersion(
            int version,
            UUID commandId,
            int perceivedEffort,
            int satisfaction,
            String note,
            Instant updatedAt
    ) {
        public boolean samePayload(int effort, int satisfactionValue, String normalizedNote) {
            return perceivedEffort == effort
                    && satisfaction == satisfactionValue
                    && java.util.Objects.equals(note, normalizedNote);
        }
    }

    public record ReflectionView(
            Lifecycle lifecycle,
            Instant firstSubmittedAt,
            StoredVersion latestVersion
    ) {
    }
}
