package com.runningcity.report.job.service;

import com.runningcity.report.coaching.activation.CoachingSessionLaneRepository;
import com.runningcity.report.coaching.activation.CoachingSessionLaneService;
import com.runningcity.report.job.input.V1ReportCompatInputFactory;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.lang.reflect.Method;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiJobCreationTransactionTest {
    @Test
    void creationRequiresTheExistingRunTransaction() throws Exception {
        Method method = AiJobCreationService.class.getMethod(
                "onFinishedPhoneRun", long.class
        );
        Transactional transactional = method.getAnnotation(Transactional.class);
        assertEquals(Propagation.MANDATORY, transactional.propagation());
    }

    @Test
    void factoryReadsPersistedEntitiesAndSanitizesInvalidScalar() {
        V1ReportCompatInputFactory.PersistedSource source =
                new V1ReportCompatInputFactory.PersistedSource(
                        11L, 7L, "NORMAL", "PHONE", -1.0, 1800,
                        360, 145, 12.0, "BEGINNER", 5.0f, null
                );

        V1ReportCompatInputFactory.FreezeDecision decision =
                new V1ReportCompatInputFactory().fromPersisted(source);

        assertTrue(!decision.valid());
        assertNull(decision.input().totalDistanceMeters());
        assertEquals(1800, decision.input().durationSeconds());
        assertEquals("BEGINNER", decision.input().fitnessLevel());
    }

    @Test
    void databaseHandoffFreezesPersistedSourceAndKeepsInvalidRun() {
        String url = System.getenv("AI_RECOVERY_DB_URL");
        Assumptions.assumeTrue(url != null, "run through tools/ai_recovery_db_contract.py");
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                url,
                System.getenv("AI_RECOVERY_DB_USER"),
                System.getenv("AI_RECOVERY_DB_PASSWORD")
        );
        JdbcClient jdbc = JdbcClient.create(dataSource);
        TransactionTemplate transaction = new TransactionTemplate(
                new DataSourceTransactionManager(dataSource)
        );
        AiJobCreationService service = new AiJobCreationService(
                jdbc, new V1ReportCompatInputFactory(), 3
        );
        long userId = insertUserAndPreference(jdbc);
        long validSession = insertSession(jdbc, userId, "c4-valid", 5000.0);

        transaction.executeWithoutResult(status -> service.onFinishedPhoneRun(validSession));
        transaction.executeWithoutResult(status -> service.onFinishedPhoneRun(validSession));

        assertEquals(1L, count(jdbc, "ai_generation_input", validSession));
        assertEquals(1L, count(jdbc, "ai_generation_job", validSession));
        assertEquals("PENDING", jobStringValue(jdbc, validSession, "state"));
        assertEquals(userId, jobLongValue(jdbc, validSession, "user_id"));
        String payload = (String) jdbc.sql("""
                SELECT input.canonical_payload::text
                FROM ai_generation_input input
                WHERE input.session_id = :sessionId
                """).param("sessionId", validSession).query(String.class).single();
        assertTrue(payload.contains("\"total_distance_m\": 5000"));
        assertTrue(!payload.contains("gps") && !payload.contains("records"));

        long invalidSession = insertSession(jdbc, userId, "c4-invalid", -1.0);
        transaction.executeWithoutResult(status -> service.onFinishedPhoneRun(invalidSession));

        assertEquals(1L, jdbc.sql(
                "SELECT count(*) FROM run_session WHERE session_id = :sessionId"
        ).param("sessionId", invalidSession).query(Long.class).single());
        assertEquals("FAILED_FINAL", jobStringValue(jdbc, invalidSession, "state"));
        assertEquals(
                "INPUT_INVALID",
                jobStringValue(jdbc, invalidSession, "last_error_code")
        );
    }

    @Test
    void selectedCoachingSessionCannotCreateCompatInputOrJob() {
        String url = System.getenv("AI_RECOVERY_DB_URL");
        Assumptions.assumeTrue(url != null, "run through tools/ai_recovery_db_contract.py");
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                url,
                System.getenv("AI_RECOVERY_DB_USER"),
                System.getenv("AI_RECOVERY_DB_PASSWORD")
        );
        JdbcClient jdbc = JdbcClient.create(dataSource);
        TransactionTemplate transaction = new TransactionTemplate(
                new DataSourceTransactionManager(dataSource)
        );
        CoachingSessionLaneService lanes = new CoachingSessionLaneService(
                new CoachingSessionLaneRepository(jdbc)
        );
        AiJobCreationService service = new AiJobCreationService(
                jdbc, new V1ReportCompatInputFactory(), 3, lanes
        );
        long userId = insertUserAndPreference(jdbc);
        long sessionId = jdbc.sql("""
                INSERT INTO run_session (
                    user_id, client_secret_key, type, device_type,
                    start_time, end_time, total_distance, duration,
                    avg_pace, avg_heart_rate, elevation,
                    coaching_generation_lane,
                    coaching_selection_policy_version,
                    coaching_selected_at
                ) VALUES (:userId, 'selected-no-compat', 'NORMAL', 'PHONE',
                          CURRENT_TIMESTAMP - INTERVAL '30 minutes', CURRENT_TIMESTAMP,
                          5000, 1800, 360, 145, 12, 'COACHING_V1',
                          'RCV2-COACHING-ADMISSION-001', CURRENT_TIMESTAMP)
                RETURNING session_id
                """).param("userId", userId).query(Long.class).single();

        transaction.executeWithoutResult(status -> service.onFinishedPhoneRun(sessionId));

        assertEquals(0L, count(jdbc, "ai_generation_input", sessionId));
        assertEquals(0L, count(jdbc, "ai_generation_job", sessionId));
    }

    private long insertUserAndPreference(JdbcClient jdbc) {
        long userId = jdbc.sql("""
                INSERT INTO users (email) VALUES (:email) RETURNING user_id
                """).param("email", "c4-" + UUID.randomUUID() + "@example.invalid")
                .query(Long.class).single();
        jdbc.sql("""
                INSERT INTO user_preferences (
                    user_id, has_running_history, fitness_level,
                    target_distance_km, resting_heart_rate, has_smart_watch
                ) VALUES (:userId, true, 'INTERMEDIATE', 10, 58, false)
                """).param("userId", userId).update();
        return userId;
    }

    private long insertSession(
            JdbcClient jdbc,
            long userId,
            String key,
            double distance
    ) {
        return jdbc.sql("""
                INSERT INTO run_session (
                    user_id, client_secret_key, type, device_type,
                    start_time, end_time, total_distance, duration,
                    avg_pace, avg_heart_rate, elevation
                ) VALUES (:userId, :key, 'NORMAL', 'PHONE',
                          CURRENT_TIMESTAMP - INTERVAL '30 minutes', CURRENT_TIMESTAMP,
                          :distance, 1800, 360, 145, 12)
                RETURNING session_id
                """).param("userId", userId).param("key", key)
                .param("distance", distance).query(Long.class).single();
    }

    private long count(JdbcClient jdbc, String table, long sessionId) {
        String sql = "SELECT count(*) FROM " + table + " WHERE session_id = :sessionId";
        return jdbc.sql(sql).param("sessionId", sessionId).query(Long.class).single();
    }

    private String jobStringValue(JdbcClient jdbc, long sessionId, String column) {
        String sql = "SELECT " + column
                + " FROM ai_generation_job WHERE session_id = :sessionId";
        return jdbc.sql(sql).param("sessionId", sessionId).query(String.class).single();
    }

    private long jobLongValue(JdbcClient jdbc, long sessionId, String column) {
        String sql = "SELECT " + column
                + " FROM ai_generation_job WHERE session_id = :sessionId";
        return jdbc.sql(sql).param("sessionId", sessionId).query(Long.class).single();
    }
}
