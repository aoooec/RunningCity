package com.runningcity.report.job.service;

import com.runningcity.report.job.input.V1ReportCompatCanonicalizer;
import com.runningcity.report.job.input.V1ReportCompatInputFactory;
import com.runningcity.report.job.input.V1ReportCompatInputV1;
import com.runningcity.report.coaching.activation.CoachingSessionLaneService;
import com.runningcity.run.port.RunCompletionJobPort;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

public class AiJobCreationService implements RunCompletionJobPort {
    private final JdbcClient jdbcClient;
    private final V1ReportCompatInputFactory inputFactory;
    private final int maxAttempts;
    private final CoachingSessionLaneService laneService;

    public AiJobCreationService(
            JdbcClient jdbcClient,
            V1ReportCompatInputFactory inputFactory,
            int maxAttempts
    ) {
        this(jdbcClient, inputFactory, maxAttempts, null);
    }

    public AiJobCreationService(
            JdbcClient jdbcClient,
            V1ReportCompatInputFactory inputFactory,
            int maxAttempts,
            CoachingSessionLaneService laneService
    ) {
        this.jdbcClient = jdbcClient;
        this.inputFactory = inputFactory;
        this.maxAttempts = maxAttempts;
        this.laneService = laneService;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void onFinishedPhoneRun(long sessionId) {
        if (laneService != null && laneService.isCoaching(sessionId)) {
            return;
        }
        V1ReportCompatInputFactory.PersistedSource source = persistedSource(sessionId);
        if (!eligible(source)) {
            return;
        }
        if (jobExists(sessionId)) {
            return;
        }
        if (source.fitnessLevel() == null || source.targetDistanceKm() == null) {
            insertWaitingJob(source);
            return;
        }
        V1ReportCompatInputFactory.FreezeDecision decision =
                inputFactory.fromPersisted(source);
        long inputId = insertOrFindInput(source, decision.input());
        if (decision.valid()) {
            insertPendingJob(source, inputId);
        } else {
            insertInvalidFinalJob(source, inputId);
        }
    }

    private V1ReportCompatInputFactory.PersistedSource persistedSource(long sessionId) {
        return jdbcClient.sql("""
                SELECT session.session_id, session.user_id, session.type,
                       session.device_type, session.total_distance AS total_distance_meters,
                       session.duration AS duration_seconds,
                       session.avg_pace AS avg_pace_seconds_per_km,
                       session.avg_heart_rate AS avg_heart_rate_bpm,
                       session.elevation AS elevation_gain_meters,
                       preference.fitness_level,
                       preference.target_distance_km,
                       preference.resting_heart_rate AS resting_heart_rate_bpm
                FROM run_session session
                LEFT JOIN user_preferences preference
                  ON preference.user_id = session.user_id
                WHERE session.session_id = :sessionId AND session.end_time IS NOT NULL
                """).param("sessionId", sessionId)
                .query(V1ReportCompatInputFactory.PersistedSource.class)
                .optional()
                .orElseThrow(() -> new DataIntegrityViolationException(
                        "Persisted finished run session is missing"
                ));
    }

    private boolean eligible(V1ReportCompatInputFactory.PersistedSource source) {
        return "NORMAL".equals(source.type())
                && "PHONE".equals(source.deviceType());
    }

    private boolean jobExists(long sessionId) {
        return jdbcClient.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM ai_generation_job
                    WHERE session_id = :sessionId AND job_type = 'RUN_REPORT_COMPAT'
                )
                """).param("sessionId", sessionId).query(Boolean.class).single();
    }

    private long insertOrFindInput(
            V1ReportCompatInputFactory.PersistedSource source,
            V1ReportCompatInputV1 input
    ) {
        V1ReportCompatCanonicalizer.CanonicalInput canonical =
                V1ReportCompatCanonicalizer.canonicalize(input);
        jdbcClient.sql("""
                INSERT INTO ai_generation_input (
                    user_id, session_id, input_kind, schema_version,
                    canonical_payload, canonical_sha256
                ) VALUES (:userId, :sessionId, 'V1_REPORT_COMPAT', 1,
                          CAST(:payload AS jsonb), :sha)
                ON CONFLICT (session_id, input_kind) DO NOTHING
                """).param("userId", source.userId())
                .param("sessionId", source.sessionId())
                .param("payload", canonical.json())
                .param("sha", canonical.sha256())
                .update();
        return jdbcClient.sql("""
                SELECT input_id FROM ai_generation_input
                WHERE session_id = :sessionId AND input_kind = 'V1_REPORT_COMPAT'
                """).param("sessionId", source.sessionId())
                .query(Long.class).single();
    }

    private void insertWaitingJob(V1ReportCompatInputFactory.PersistedSource source) {
        jdbcClient.sql("""
                INSERT INTO ai_generation_job (
                    user_id, session_id, input_id, job_type, state, max_attempts
                ) VALUES (:userId, :sessionId, NULL, 'RUN_REPORT_COMPAT',
                          'WAITING_FOR_INPUTS', :maxAttempts)
                ON CONFLICT (session_id, job_type) DO NOTHING
                """).param("userId", source.userId())
                .param("sessionId", source.sessionId())
                .param("maxAttempts", maxAttempts).update();
    }

    private void insertPendingJob(
            V1ReportCompatInputFactory.PersistedSource source,
            long inputId
    ) {
        jdbcClient.sql("""
                INSERT INTO ai_generation_job (
                    user_id, session_id, input_id, job_type, state, max_attempts
                ) VALUES (:userId, :sessionId, :inputId,
                          'RUN_REPORT_COMPAT', 'PENDING', :maxAttempts)
                ON CONFLICT (session_id, job_type) DO NOTHING
                """).param("userId", source.userId())
                .param("sessionId", source.sessionId())
                .param("inputId", inputId)
                .param("maxAttempts", maxAttempts).update();
    }

    private void insertInvalidFinalJob(
            V1ReportCompatInputFactory.PersistedSource source,
            long inputId
    ) {
        jdbcClient.sql("""
                INSERT INTO ai_generation_job (
                    user_id, session_id, input_id, job_type, state, max_attempts,
                    last_error_code, completed_at
                ) VALUES (:userId, :sessionId, :inputId, 'RUN_REPORT_COMPAT',
                          'FAILED_FINAL', :maxAttempts, 'INPUT_INVALID', CURRENT_TIMESTAMP)
                ON CONFLICT (session_id, job_type) DO NOTHING
                """).param("userId", source.userId())
                .param("sessionId", source.sessionId())
                .param("inputId", inputId)
                .param("maxAttempts", maxAttempts).update();
    }
}
