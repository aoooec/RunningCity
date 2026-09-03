package com.runningcity.run.reflection;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RunReflectionSchemaDatabaseTest {
    @Test
    void lifecycleConstraintsAndPendingIndexAreEnforced() {
        Fixture fixture = fixture();
        long user = fixture.user();
        try {
            long eligible = fixture.session(user, "NORMAL", "PHONE", true, true);
            assertThrows(DataAccessException.class, () -> fixture.jdbc.sql("""
                    WITH decision AS MATERIALIZED (
                        SELECT clock_timestamp() AS decided_at
                    )
                    UPDATE run_session rs
                    SET reflection_wait_started_at = decision.decided_at,
                        reflection_deadline_at = decision.decided_at + INTERVAL '29 minutes'
                    FROM decision
                    WHERE session_id = :sessionId
                    """).param("sessionId", eligible).update());

            long entry = fixture.session(user, "ENTRY", "PHONE", true, true);
            assertThrows(DataAccessException.class, () -> fixture.startWaiting(entry));

            assertEquals(1L, fixture.jdbc.sql("""
                    SELECT count(*)
                    FROM pg_indexes
                    WHERE schemaname = current_schema()
                      AND indexname = 'run_session_reflection_pending_deadline_idx'
                    """).query(Long.class).single());
        } finally {
            fixture.cleanup(user);
        }
    }

    @Test
    void terminalBoundaryAndLifecycleAreImmutable() {
        Fixture fixture = fixture();
        long user = fixture.user();
        try {
            long submittedAtDeadline = fixture.waitingSession(user, 30);
            assertThrows(DataAccessException.class, () -> fixture.jdbc.sql("""
                    UPDATE run_session
                    SET reflection_terminal_reason = 'SUBMITTED',
                        reflection_terminal_at = reflection_deadline_at
                    WHERE session_id = :sessionId
                    """).param("sessionId", submittedAtDeadline).update());

            long timeoutBeforeDeadline = fixture.waitingSession(user, -30);
            assertThrows(DataAccessException.class, () -> fixture.jdbc.sql("""
                    UPDATE run_session
                    SET reflection_terminal_reason = 'TIMED_OUT',
                        reflection_terminal_at = reflection_wait_started_at
                    WHERE session_id = :sessionId
                    """).param("sessionId", timeoutBeforeDeadline).update());

            long terminal = fixture.waitingSession(user, -30);
            fixture.jdbc.sql("""
                    UPDATE run_session
                    SET reflection_terminal_reason = 'SKIPPED_BY_USER',
                        reflection_terminal_at = reflection_wait_started_at + INTERVAL '1 minute'
                    WHERE session_id = :sessionId
                    """).param("sessionId", terminal).update();
            assertThrows(DataAccessException.class, () -> fixture.jdbc.sql("""
                    UPDATE run_session
                    SET reflection_terminal_reason = 'TIMED_OUT',
                        reflection_terminal_at = reflection_deadline_at
                    WHERE session_id = :sessionId
                    """).param("sessionId", terminal).update());
            assertThrows(DataAccessException.class, () -> fixture.jdbc.sql("""
                    UPDATE run_session
                    SET reflection_wait_started_at = reflection_wait_started_at - INTERVAL '1 minute',
                        reflection_deadline_at = reflection_deadline_at - INTERVAL '1 minute'
                    WHERE session_id = :sessionId
                    """).param("sessionId", terminal).update());
        } finally {
            fixture.cleanup(user);
        }
    }

    @Test
    void versionsEnforceIdentityBoundsUnicodeLengthAndImmutability() {
        Fixture fixture = fixture();
        long user = fixture.user();
        try {
            long session = fixture.waitingSession(user, -30);
            UUID command = UUID.randomUUID();
            fixture.version(session, 1, command, 5, 3, "😀".repeat(500));
            assertThrows(DataAccessException.class, () ->
                    fixture.version(session, 2, command, 4, 2, null));
            assertThrows(DataAccessException.class, () ->
                    fixture.version(session, 0, UUID.randomUUID(), 4, 2, null));
            assertThrows(DataAccessException.class, () ->
                    fixture.version(session, 2, UUID.randomUUID(), 0, 2, null));
            assertThrows(DataAccessException.class, () ->
                    fixture.version(session, 2, UUID.randomUUID(), 4, 4, null));
            assertThrows(DataAccessException.class, () ->
                    fixture.version(session, 2, UUID.randomUUID(), 4, 2, "😀".repeat(501)));
            assertThrows(DataAccessException.class, () -> fixture.jdbc.sql("""
                    UPDATE run_reflection_version
                    SET perceived_effort = 1
                    WHERE session_id = :sessionId AND version_no = 1
                    """).param("sessionId", session).update());
            assertEquals(500L, fixture.jdbc.sql("""
                    SELECT char_length(note)
                    FROM run_reflection_version
                    WHERE session_id = :sessionId AND version_no = 1
                    """).param("sessionId", session).query(Long.class).single());
        } finally {
            fixture.cleanup(user);
        }
    }

    private Fixture fixture() {
        String url = System.getenv("AI_RECOVERY_DB_URL");
        Assumptions.assumeTrue(url != null, "run through tools/ai_recovery_db_contract.py");
        return new Fixture(JdbcClient.create(new DriverManagerDataSource(
                url,
                System.getenv("AI_RECOVERY_DB_USER"),
                System.getenv("AI_RECOVERY_DB_PASSWORD")
        )));
    }

    private static final class Fixture {
        private final JdbcClient jdbc;

        private Fixture(JdbcClient jdbc) {
            this.jdbc = jdbc;
        }

        long user() {
            return jdbc.sql("INSERT INTO users (email) VALUES (:email) RETURNING user_id")
                    .param("email", "reflection-schema-" + UUID.randomUUID() + "@example.invalid")
                    .query(Long.class).single();
        }

        long session(long user, String type, String device, boolean finalized, boolean fingerprint) {
            return jdbc.sql("""
                    INSERT INTO run_session (
                        user_id, type, device_type, start_time, end_time,
                        finish_payload_schema_version, finish_payload_sha256
                    ) VALUES (
                        :userId, :type, :device, clock_timestamp() - INTERVAL '1 hour',
                        CASE WHEN :finalized THEN clock_timestamp() ELSE NULL END,
                        CASE WHEN :fingerprint THEN 1 ELSE NULL END,
                        CASE WHEN :fingerprint THEN :sha ELSE NULL END
                    ) RETURNING session_id
                    """).param("userId", user)
                    .param("type", type)
                    .param("device", device)
                    .param("finalized", finalized)
                    .param("fingerprint", fingerprint)
                    .param("sha", "a".repeat(64))
                    .query(Long.class).single();
        }

        long waitingSession(long user, int startMinutesFromNow) {
            long session = session(user, "NORMAL", "PHONE", true, true);
            jdbc.sql("""
                    WITH decision AS MATERIALIZED (
                        SELECT clock_timestamp() AS decided_at
                    )
                    UPDATE run_session rs
                    SET reflection_wait_started_at =
                            decision.decided_at + (:offset || ' minutes')::interval,
                        reflection_deadline_at =
                            decision.decided_at + (:deadline || ' minutes')::interval
                    FROM decision
                    WHERE rs.session_id = :sessionId
                    """).param("offset", startMinutesFromNow)
                    .param("deadline", startMinutesFromNow + 30)
                    .param("sessionId", session).update();
            return session;
        }

        void startWaiting(long session) {
            jdbc.sql("""
                    WITH decision AS MATERIALIZED (
                        SELECT clock_timestamp() AS decided_at
                    )
                    UPDATE run_session rs
                    SET reflection_wait_started_at = decision.decided_at,
                        reflection_deadline_at = decision.decided_at + INTERVAL '30 minutes'
                    FROM decision
                    WHERE rs.session_id = :sessionId
                    """).param("sessionId", session).update();
        }

        void version(
                long session,
                int version,
                UUID command,
                int effort,
                int satisfaction,
                String note
        ) {
            jdbc.sql("""
                    INSERT INTO run_reflection_version (
                        session_id, version_no, command_id,
                        perceived_effort, satisfaction, note
                    ) VALUES (
                        :sessionId, :version, :command,
                        :effort, :satisfaction, :note
                    )
                    """).param("sessionId", session)
                    .param("version", version)
                    .param("command", command)
                    .param("effort", effort)
                    .param("satisfaction", satisfaction)
                    .param("note", note)
                    .update();
        }

        void cleanup(long user) {
            jdbc.sql("DELETE FROM run_session WHERE user_id = :userId")
                    .param("userId", user).update();
            jdbc.sql("DELETE FROM users WHERE user_id = :userId")
                    .param("userId", user).update();
        }
    }
}
