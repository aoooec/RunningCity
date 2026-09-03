package com.runningcity.report.coaching.input;

import com.runningcity.report.coaching.readiness.CoachingReadinessActivator;
import com.runningcity.report.coaching.readiness.CoachingReadinessRepository;
import com.runningcity.report.coaching.readiness.CoachingReadinessSourceSet;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import javax.sql.DataSource;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoachingInputDatabaseTest {

    @Test
    void freezeIsConcurrentOwnerScopedAndRetainsOnlyFrozenEvidence() throws Exception {
        try (Fixture fixture = fixture();
             ExecutorService executor = Executors.newFixedThreadPool(2)) {
            long owner = fixture.user();
            SourceSet source = fixture.currentWithAnchor(owner, 5_000L, 4_800L);
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);

            Future<?> direct = executor.submit(() -> {
                ready.countDown();
                fixture.await(start);
                fixture.freezer.freezeIfReady(source.sourceSetId());
            });
            Future<?> reconciled = executor.submit(() -> {
                ready.countDown();
                fixture.await(start);
                fixture.reconciler.reconcileOne();
            });
            assertTrue(ready.await(2, TimeUnit.SECONDS));
            start.countDown();
            direct.get(5, TimeUnit.SECONDS);
            reconciled.get(5, TimeUnit.SECONDS);

            assertEquals(1L, fixture.inputCount(source.currentSessionId()));
            assertEquals("SELECTED", fixture.anchorState(source.currentSessionId()));
            assertEquals(4_800L, fixture.anchorMetres(source.currentSessionId()));
            assertTrue(fixture.payloadTextMatchesJson(source.currentSessionId()));
            assertEquals(
                    fixture.canonicalHash(source.currentSessionId()),
                    sha256(fixture.canonicalText(source.currentSessionId()))
            );

            assertThrows(DataAccessException.class,
                    () -> fixture.deleteSnapshot(source.anchorSnapshotId()));
            assertThrows(DataAccessException.class,
                    () -> fixture.mutateInput(source.currentSessionId()));

            fixture.deleteSession(source.currentSessionId());
            assertEquals(0L, fixture.inputCount(source.currentSessionId()));
            fixture.deleteSnapshot(source.anchorSnapshotId());
        }
    }

    @Test
    void v10RejectsNullAndMismatchedPayloadOrRelationalEvidence() {
        try (Fixture fixture = fixture()) {
            long owner = fixture.user();
            SourceSet source = fixture.currentWithAnchor(owner, 5_000L, 4_800L);
            fixture.freezer.freezeIfReady(source.sourceSetId()).orElseThrow();
            fixture.copyFrozenInput(source.currentSessionId());

            fixture.assertCandidateRejected("UPDATE coaching_input_candidate "
                    + "SET current_distance_metres = current_distance_metres + 1");
            fixture.assertCandidateRejected("UPDATE coaching_input_candidate SET "
                    + "canonical_payload = jsonb_set(canonical_payload, "
                    + "'{current,distance_status}', 'null'::jsonb), "
                    + "canonical_payload_text = jsonb_set(canonical_payload, "
                    + "'{current,distance_status}', 'null'::jsonb)::text");
            fixture.assertCandidateRejected("UPDATE coaching_input_candidate SET "
                    + "canonical_payload = jsonb_set(canonical_payload, "
                    + "'{envelope,policy_version}', 'null'::jsonb), "
                    + "canonical_payload_text = jsonb_set(canonical_payload, "
                    + "'{envelope,policy_version}', 'null'::jsonb)::text");
            fixture.assertCandidateRejected("UPDATE coaching_input_candidate "
                    + "SET current_distance_status = NULL");
            fixture.assertCandidateRejected("UPDATE coaching_input_candidate "
                    + "SET prior_anchor_distance_metres = prior_anchor_distance_metres + 100");

            assertEquals(1L, fixture.inputCount(source.currentSessionId()));
        }
    }

    @Test
    void anotherOwnersAnchorCannotBecomeTheCurrentOwnersBaseline() {
        try (Fixture fixture = fixture()) {
            long ownerWithAnchor = fixture.user();
            fixture.currentWithAnchor(ownerWithAnchor, 5_000L, 4_800L);
            long ownerWithoutAnchor = fixture.user();
            SourceSet source = fixture.currentWithoutAnchor(ownerWithoutAnchor, 5_000L);

            fixture.freezer.freezeIfReady(source.sourceSetId()).orElseThrow();

            assertEquals("NONE_IN_WINDOW", fixture.anchorState(source.currentSessionId()));
            assertNull(fixture.anchorMetres(source.currentSessionId()));
        }
    }

    private Fixture fixture() {
        String url = System.getenv("AI_RECOVERY_DB_URL");
        Assumptions.assumeTrue(url != null, "run through tools/ai_recovery_db_contract.py");
        return new Fixture(new DriverManagerDataSource(
                url,
                System.getenv("AI_RECOVERY_DB_USER"),
                System.getenv("AI_RECOVERY_DB_PASSWORD")
        ));
    }

    private static String sha256(String text) {
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    @Configuration
    @EnableTransactionManagement(proxyTargetClass = true)
    static class TransactionConfiguration {
    }

    private static final class Fixture implements AutoCloseable {
        private final AnnotationConfigApplicationContext context;
        private final JdbcClient jdbc;
        private final List<Long> users = new ArrayList<>();
        private final CoachingReadinessActivator activator;
        private final CoachingInputFreezer freezer;
        private final CoachingInputReconciler reconciler;

        private Fixture(DriverManagerDataSource dataSource) {
            context = new AnnotationConfigApplicationContext();
            context.register(TransactionConfiguration.class);
            context.registerBean(DataSource.class, () -> dataSource);
            context.registerBean(PlatformTransactionManager.class,
                    () -> new DataSourceTransactionManager(dataSource));
            context.registerBean(JdbcClient.class, () -> JdbcClient.create(dataSource));
            context.registerBean(CoachingReadinessRepository.class);
            context.registerBean(CoachingReadinessActivator.class);
            context.registerBean(CoachingInputRepository.class);
            context.registerBean(CoachingInputFreezer.class);
            context.registerBean(CoachingInputReconciler.class);
            context.refresh();
            jdbc = context.getBean(JdbcClient.class);
            activator = context.getBean(CoachingReadinessActivator.class);
            freezer = context.getBean(CoachingInputFreezer.class);
            reconciler = context.getBean(CoachingInputReconciler.class);
        }

        private long user() {
            long id = jdbc.sql("INSERT INTO users (email) VALUES (:email) RETURNING user_id")
                    .param("email", "coaching-input-" + UUID.randomUUID() + "@example.invalid")
                    .query(Long.class).single();
            users.add(id);
            return id;
        }

        private SourceSet currentWithAnchor(long owner, long currentMetres, long anchorMetres) {
            Instant currentStart = Instant.now().truncatedTo(ChronoUnit.MICROS);
            Run anchor = run(owner, currentStart.minus(7, ChronoUnit.DAYS), anchorMetres, false);
            return sourceSet(owner, currentStart, currentMetres, anchor.snapshotId());
        }

        private SourceSet currentWithoutAnchor(long owner, long currentMetres) {
            return sourceSet(owner, Instant.now().truncatedTo(ChronoUnit.MICROS), currentMetres, null);
        }

        private SourceSet sourceSet(
                long owner,
                Instant currentStart,
                long currentMetres,
                Long ignoredAnchorSnapshot
        ) {
            Run current = run(owner, currentStart, currentMetres, true);
            CoachingReadinessSourceSet sourceSet = activator.activateIfReady(current.sessionId())
                    .orElseThrow();
            return new SourceSet(sourceSet.sourceSetId(), current.sessionId(), current.snapshotId(),
                    ignoredAnchorSnapshot == null ? null : ignoredAnchorSnapshot);
        }

        private Run run(long owner, Instant start, long metres, boolean submitted) {
            Instant terminalAt = start.plusSeconds(1_801);
            long session = jdbc.sql("""
                    INSERT INTO run_session (
                        user_id, type, device_type, start_time, end_time,
                        finish_payload_schema_version, finish_payload_sha256,
                        reflection_wait_started_at, reflection_deadline_at,
                        reflection_terminal_reason, reflection_terminal_at
                    ) VALUES (
                        :owner, 'NORMAL', 'PHONE', :start, :end, 1, :sha,
                        :wait, :deadline, :reason, :terminalAt
                    ) RETURNING session_id
                    """)
                    .param("owner", owner).param("start", offset(start))
                    .param("end", offset(start.plusSeconds(1_800)))
                    .param("sha", sha(owner, start)).param("wait", offset(start.plusSeconds(1_800)))
                    .param("deadline", offset(start.plusSeconds(3_600)))
                    .param("reason", submitted ? "SUBMITTED" : "SKIPPED_BY_USER")
                    .param("terminalAt", offset(terminalAt)).query(Long.class).single();
            if (submitted) {
                jdbc.sql("""
                        INSERT INTO run_reflection_version (
                            session_id, version_no, command_id, perceived_effort,
                            satisfaction, note, updated_at
                        ) VALUES (:session, 1, :command, 1, 3, NULL, :updatedAt)
                        """).param("session", session).param("command", UUID.randomUUID())
                        .param("updatedAt", offset(terminalAt)).update();
            }
            long snapshot = jdbc.sql("""
                    INSERT INTO run_distance_analysis_snapshot (
                        source_session_id, owner_user_id, source_run_type,
                        source_device_type, source_finish_schema_version,
                        source_finish_sha256, snapshot_contract_version, source, unit,
                        status, reason, canonical_metres
                    ) SELECT session_id, user_id, type, device_type,
                             finish_payload_schema_version, finish_payload_sha256,
                             'RCV2-DISTANCE-SNAPSHOT-001', 'ROUTE_DERIVED', 'METRES',
                             'AVAILABLE', 'NONE', :metres
                    FROM run_session WHERE session_id = :session AND user_id = :owner
                    RETURNING analysis_snapshot_id
                    """).param("metres", metres).param("session", session).param("owner", owner)
                    .query(Long.class).single();
            return new Run(session, snapshot);
        }

        private void copyFrozenInput(long session) {
            jdbc.sql("DROP TABLE IF EXISTS coaching_input_candidate_base").update();
            jdbc.sql("""
                    CREATE TABLE coaching_input_candidate_base AS
                    SELECT * FROM ai_generation_input
                    WHERE session_id = :session AND input_kind = 'RUN_COACHING_V1'
                    """).param("session", session).update();
        }

        private void assertCandidateRejected(String mutation) {
            jdbc.sql("DROP TABLE IF EXISTS coaching_input_candidate").update();
            jdbc.sql("""
                    CREATE TABLE coaching_input_candidate AS
                    SELECT * FROM coaching_input_candidate_base
                    """).update();
            jdbc.sql("DELETE FROM ai_generation_input WHERE session_id = ("
                    + "SELECT session_id FROM coaching_input_candidate LIMIT 1)").update();
            jdbc.sql(mutation).update();
            assertThrows(DataAccessException.class, () -> jdbc.sql("""
                    INSERT INTO ai_generation_input OVERRIDING SYSTEM VALUE
                    SELECT * FROM coaching_input_candidate
                    """).update());
            jdbc.sql("""
                    INSERT INTO ai_generation_input OVERRIDING SYSTEM VALUE
                    SELECT * FROM coaching_input_candidate_base
                    """).update();
            jdbc.sql("DELETE FROM coaching_input_candidate").update();
        }

        private long inputCount(long session) {
            return jdbc.sql("SELECT count(*) FROM ai_generation_input WHERE session_id = :session")
                    .param("session", session).query(Long.class).single();
        }

        private String anchorState(long session) {
            return jdbc.sql("""
                    SELECT prior_anchor_state FROM ai_generation_input
                    WHERE session_id = :session AND input_kind = 'RUN_COACHING_V1'
                    """).param("session", session).query(String.class).single();
        }

        private Long anchorMetres(long session) {
            return jdbc.sql("""
                    SELECT prior_anchor_distance_metres FROM ai_generation_input
                    WHERE session_id = :session AND input_kind = 'RUN_COACHING_V1'
                    """).param("session", session).query(Long.class).optional().orElse(null);
        }

        private boolean payloadTextMatchesJson(long session) {
            return jdbc.sql("""
                    SELECT canonical_payload_text::jsonb = canonical_payload
                    FROM ai_generation_input
                    WHERE session_id = :session AND input_kind = 'RUN_COACHING_V1'
                    """).param("session", session).query(Boolean.class).single();
        }

        private String canonicalText(long session) {
            return jdbc.sql("""
                    SELECT canonical_payload_text FROM ai_generation_input
                    WHERE session_id = :session AND input_kind = 'RUN_COACHING_V1'
                    """).param("session", session).query(String.class).single();
        }

        private String canonicalHash(long session) {
            return jdbc.sql("""
                    SELECT canonical_sha256 FROM ai_generation_input
                    WHERE session_id = :session AND input_kind = 'RUN_COACHING_V1'
                    """).param("session", session).query(String.class).single();
        }

        private void mutateInput(long session) {
            jdbc.sql("UPDATE ai_generation_input SET profile_goal_state = 'ALTERED' "
                    + "WHERE session_id = :session").param("session", session).update();
        }

        private void deleteSnapshot(long snapshot) {
            jdbc.sql("DELETE FROM run_distance_analysis_snapshot WHERE analysis_snapshot_id = :id")
                    .param("id", snapshot).update();
        }

        private void deleteSession(long session) {
            jdbc.sql("DELETE FROM run_session WHERE session_id = :session")
                    .param("session", session).update();
        }

        private void await(CountDownLatch latch) {
            try {
                if (!latch.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("test latch timeout");
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("test latch interrupted", interrupted);
            }
        }

        @Override
        public void close() {
            jdbc.sql("DROP TABLE IF EXISTS coaching_input_candidate").update();
            jdbc.sql("DROP TABLE IF EXISTS coaching_input_candidate_base").update();
            for (long user : users) {
                jdbc.sql("DELETE FROM run_session WHERE user_id = :user")
                        .param("user", user).update();
                jdbc.sql("DELETE FROM users WHERE user_id = :user")
                        .param("user", user).update();
            }
            context.close();
        }

        private static OffsetDateTime offset(Instant value) {
            return value.atOffset(ZoneOffset.UTC);
        }

        private static String sha(long owner, Instant start) {
            String seed = Long.toHexString(owner) + Long.toHexString(start.getEpochSecond());
            return (seed + "0".repeat(64)).substring(0, 64);
        }
    }

    private record Run(long sessionId, long snapshotId) {
    }

    private record SourceSet(
            long sourceSetId,
            long currentSessionId,
            long currentSnapshotId,
            Long anchorSnapshotId
    ) {
    }
}
