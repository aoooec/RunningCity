package com.runningcity.report.job.service;

import com.runningcity.global.exception.BaseException;
import com.runningcity.global.response.CommonResponseCode;
import com.runningcity.report.coaching.activation.CoachingActivationResponseCode;
import com.runningcity.report.coaching.activation.CoachingSessionLaneRepository;
import com.runningcity.report.coaching.activation.CoachingSessionLaneService;
import com.runningcity.report.dto.AiReportGenerationResponse;
import com.runningcity.report.job.input.V1ReportCompatInputFactory;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AiJobQueryServiceTest {
    @Test
    void manualRequestIsOwnerScopedIdempotentAndNeverCallsProvider() {
        Fixture fixture = fixture();
        long owner = fixture.user(true, "manual-owner@example.invalid");
        long stranger = fixture.user(false, "manual-stranger@example.invalid");
        long session = fixture.session(owner, "manual-phone", "PHONE");

        BaseException hidden = assertThrows(
                BaseException.class,
                () -> fixture.request(stranger, session)
        );
        assertEquals(CommonResponseCode.NOT_FOUND, hidden.getResponseCode());
        assertEquals(0L, fixture.count("ai_generation_job", session));

        AiReportGenerationResponse first = fixture.request(owner, session);
        AiReportGenerationResponse duplicate = fixture.request(owner, session);

        assertEquals("PENDING", first.state());
        assertEquals("WAIT", first.nextAction());
        assertEquals(null, first.errorCode());
        assertEquals(null, first.content());
        assertEquals(first, duplicate);
        assertEquals(1L, fixture.count("ai_generation_input", session));
        assertEquals(1L, fixture.count("ai_generation_job", session));
        assertEquals(0L, fixture.countAttempts(session));
    }

    @Test
    void selectedCoachingOwnerGetsConflictAndNoLegacyCompatJob() {
        Fixture fixture = fixture();
        long owner = fixture.user(true, "manual-coaching@example.invalid");
        long session = fixture.session(owner, "manual-coaching", "PHONE", true);

        BaseException conflict = assertThrows(
                BaseException.class,
                () -> fixture.request(owner, session)
        );

        assertEquals(
                CoachingActivationResponseCode.LEGACY_GENERATION_DISABLED,
                conflict.getResponseCode()
        );
        assertEquals(0L, fixture.count("ai_generation_input", session));
        assertEquals(0L, fixture.count("ai_generation_job", session));
    }

    @Test
    void manualRequestMapsDurableStatesAndFailsClosedOnMissingReport() {
        Fixture fixture = fixture();
        long owner = fixture.user(true, "manual-states@example.invalid");
        long session = fixture.session(owner, "manual-states", "PHONE");
        assertEquals("PENDING", fixture.request(owner, session).state());

        fixture.jobState(session, "PROCESSING", null);
        AiReportGenerationResponse processing = fixture.request(owner, session);
        assertEquals("PROCESSING", processing.state());
        assertEquals("WAIT", processing.nextAction());
        fixture.jobState(session, "FAILED_RETRYABLE", "PROVIDER_5XX");
        AiReportGenerationResponse retryable = fixture.request(owner, session);
        assertEquals(
                "WAIT_FOR_DURABLE_RETRY",
                retryable.nextAction()
        );
        assertEquals("PROVIDER_5XX", retryable.errorCode());
        fixture.jobState(session, "FAILED_FINAL", "ATTEMPTS_EXHAUSTED");
        AiReportGenerationResponse failedFinal = fixture.request(owner, session);
        assertEquals("FAILED_FINAL", failedFinal.state());
        assertEquals("NONE", failedFinal.nextAction());
        assertEquals("ATTEMPTS_EXHAUSTED", failedFinal.errorCode());
        fixture.jobState(session, "SUCCEEDED", null);
        AiReportGenerationResponse inconsistent = fixture.request(owner, session);
        assertEquals("FAILED_FINAL", inconsistent.state());
        assertEquals("REPORT_MISSING_AFTER_SUCCESS", inconsistent.errorCode());

        fixture.insertReport(session, "stored report");
        AiReportGenerationResponse recovered = fixture.request(owner, session);
        assertEquals("SUCCEEDED", recovered.state());
        assertEquals("NONE", recovered.nextAction());
        assertEquals(null, recovered.errorCode());
        assertEquals("stored report", recovered.content());
        assertEquals(0L, fixture.countAttempts(session));
    }

    @Test
    void missingInputsWaitAndWatchSessionsRemainOutsideRecoveryScope() {
        Fixture fixture = fixture();
        long noPreference = fixture.user(false, "manual-wait@example.invalid");
        long waiting = fixture.session(noPreference, "manual-wait", "PHONE");
        AiReportGenerationResponse waitingResponse = fixture.request(noPreference, waiting);
        assertEquals("WAITING_FOR_INPUTS", waitingResponse.state());
        assertEquals("WAIT_FOR_INPUTS", waitingResponse.nextAction());

        long watchOwner = fixture.user(true, "manual-watch@example.invalid");
        long watch = fixture.session(watchOwner, "manual-watch", "WATCH");
        AiReportGenerationResponse watchResponse = fixture.request(watchOwner, watch);
        assertEquals("NOT_ELIGIBLE", watchResponse.state());
        assertEquals("NOT_ELIGIBLE", watchResponse.errorCode());
        assertEquals(0L, fixture.count("ai_generation_job", watch));
        assertEquals(0L, fixture.count("run_ai_report", watch));
    }

    private Fixture fixture() {
        String url = System.getenv("AI_RECOVERY_DB_URL");
        Assumptions.assumeTrue(url != null, "run through tools/ai_recovery_db_contract.py");
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                url,
                System.getenv("AI_RECOVERY_DB_USER"),
                System.getenv("AI_RECOVERY_DB_PASSWORD")
        );
        JdbcClient jdbc = JdbcClient.create(dataSource);
        CoachingSessionLaneService lanes = new CoachingSessionLaneService(
                new CoachingSessionLaneRepository(jdbc)
        );
        AiJobCreationService creation = new AiJobCreationService(
                jdbc, new V1ReportCompatInputFactory(), 3, lanes
        );
        return new Fixture(
                jdbc,
                new TransactionTemplate(new DataSourceTransactionManager(dataSource)),
                new AiJobQueryService(jdbc, creation, lanes)
        );
    }

    private record Fixture(
            JdbcClient jdbc,
            TransactionTemplate transaction,
            AiJobQueryService service
    ) {
        AiReportGenerationResponse request(long userId, long sessionId) {
            return transaction.execute(status -> service.request(userId, sessionId));
        }

        long user(boolean preference, String email) {
            long userId = jdbc.sql("INSERT INTO users (email) VALUES (:email) RETURNING user_id")
                    .param("email", email).query(Long.class).single();
            if (preference) {
                jdbc.sql("""
                        INSERT INTO user_preferences (
                            user_id, has_running_history, fitness_level,
                            target_distance_km, resting_heart_rate, has_smart_watch
                        ) VALUES (:userId, true, 'INTERMEDIATE', 10, 58, false)
                        """).param("userId", userId).update();
            }
            return userId;
        }

        long session(long userId, String key, String device) {
            return session(userId, key, device, false);
        }

        long session(long userId, String key, String device, boolean coaching) {
            return jdbc.sql("""
                    INSERT INTO run_session (
                        user_id, client_secret_key, type, device_type,
                        start_time, end_time, total_distance, duration,
                        avg_pace, avg_heart_rate, elevation,
                        coaching_generation_lane,
                        coaching_selection_policy_version,
                        coaching_selected_at
                    ) VALUES (:userId, :key, 'NORMAL', :device,
                              CURRENT_TIMESTAMP - INTERVAL '30 minutes', CURRENT_TIMESTAMP,
                              5000, 1800, 360, 145, 12,
                              :lane, :policy,
                              CASE WHEN CAST(:lane AS varchar) IS NULL
                                   THEN NULL ELSE CURRENT_TIMESTAMP END)
                    RETURNING session_id
                    """).param("userId", userId).param("key", key)
                    .param("device", device)
                    .param("lane", coaching ? "COACHING_V1" : null)
                    .param(
                            "policy",
                            coaching ? "RCV2-COACHING-ADMISSION-001" : null
                    )
                    .query(Long.class).single();
        }

        void jobState(long sessionId, String state, String error) {
            jdbc.sql("""
                    UPDATE ai_generation_job SET state=:state,
                        lease_owner=CASE WHEN :state='PROCESSING' THEN 'test-worker' END,
                        lease_expires_at=CASE WHEN :state='PROCESSING'
                            THEN CURRENT_TIMESTAMP + INTERVAL '1 minute' END,
                        last_error_code=:error,
                        next_attempt_at=CASE WHEN :state='FAILED_RETRYABLE'
                            THEN CURRENT_TIMESTAMP + INTERVAL '1 minute' END,
                        completed_at=CASE WHEN :state IN ('SUCCEEDED', 'FAILED_FINAL')
                            THEN CURRENT_TIMESTAMP END
                    WHERE session_id=:sessionId
                    """).param("state", state).param("error", error)
                    .param("sessionId", sessionId).update();
        }

        void insertReport(long sessionId, String content) {
            jdbc.sql("""
                    INSERT INTO run_ai_report (session_id, content, model)
                    VALUES (:sessionId, :content, 'test-model')
                    """).param("sessionId", sessionId).param("content", content).update();
        }

        long count(String table, long sessionId) {
            return jdbc.sql("SELECT count(*) FROM " + table + " WHERE session_id=:sessionId")
                    .param("sessionId", sessionId).query(Long.class).single();
        }

        long countAttempts(long sessionId) {
            return jdbc.sql("""
                    SELECT count(*) FROM ai_generation_attempt attempt
                    JOIN ai_generation_job job ON job.job_id=attempt.job_id
                    WHERE job.session_id=:sessionId
                    """).param("sessionId", sessionId).query(Long.class).single();
        }
    }
}
