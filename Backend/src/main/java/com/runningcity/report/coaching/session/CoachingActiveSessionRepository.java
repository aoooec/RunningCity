package com.runningcity.report.coaching.session;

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
public class CoachingActiveSessionRepository {
    private final JdbcClient jdbc;

    public boolean lockOwner(long ownerUserId) {
        return jdbc.sql("SELECT user_id FROM users WHERE user_id=:owner FOR UPDATE")
                .param("owner", ownerUserId).query(Long.class).optional().isPresent();
    }

    public Optional<OpenSession> findOpen(long ownerUserId) {
        return jdbc.sql("""
                SELECT session_id, coaching_selected_at
                FROM run_session
                WHERE user_id=:owner
                  AND coaching_generation_lane='COACHING_V1'
                  AND end_time IS NULL
                  AND coaching_cancelled_at IS NULL
                """).param("owner", ownerUserId).query(this::mapOpen).optional();
    }

    public Optional<TerminalCandidate> findOwnedForUpdate(long ownerUserId, long sessionId) {
        return jdbc.sql("""
                SELECT session_id, end_time, coaching_cancelled_at
                FROM run_session
                WHERE session_id=:session AND user_id=:owner
                  AND coaching_generation_lane='COACHING_V1'
                FOR UPDATE
                """).param("session", sessionId).param("owner", ownerUserId)
                .query((rs, row) -> new TerminalCandidate(
                        rs.getLong("session_id"), instant(rs, "end_time"),
                        instant(rs, "coaching_cancelled_at")
                )).optional();
    }

    public Instant cancel(long sessionId) {
        return jdbc.sql("""
                UPDATE run_session
                SET coaching_cancelled_at=clock_timestamp()
                WHERE session_id=:session
                  AND end_time IS NULL
                  AND coaching_cancelled_at IS NULL
                RETURNING coaching_cancelled_at
                """).param("session", sessionId)
                .query(OffsetDateTime.class).single().toInstant();
    }

    private OpenSession mapOpen(ResultSet rs, int row) throws SQLException {
        return new OpenSession(
                rs.getLong("session_id"),
                rs.getObject("coaching_selected_at", OffsetDateTime.class).toInstant()
        );
    }

    private Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    public record OpenSession(long sessionId, Instant openedAt) {
    }

    public record TerminalCandidate(long sessionId, Instant endTime, Instant cancelledAt) {
    }
}
