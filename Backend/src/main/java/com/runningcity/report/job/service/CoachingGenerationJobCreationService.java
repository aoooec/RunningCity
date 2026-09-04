package com.runningcity.report.job.service;

import com.runningcity.report.coaching.input.CoachingInputFreezer;
import com.runningcity.report.coaching.input.CoachingInputRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/** Default-OFF creation primitive; no finish hook or scheduler invokes it in RCV2-32B/C. */
public final class CoachingGenerationJobCreationService {
    private final JdbcClient jdbc;
    private final CoachingInputRepository inputs;
    private final CoachingInputFreezer freezer;
    private final int maxAttempts;

    public CoachingGenerationJobCreationService(
            JdbcClient jdbc, CoachingInputRepository inputs, CoachingInputFreezer freezer, int maxAttempts
    ) {
        this.jdbc = jdbc; this.inputs = inputs; this.freezer = freezer; this.maxAttempts = maxAttempts;
    }

    @Transactional
    public Optional<Long> createPendingFromSourceSet(long sourceSetId) {
        Optional<CoachingInputRepository.CurrentSource> source = inputs.lockCurrentSource(sourceSetId);
        if (source.isEmpty()) return Optional.empty();
        Optional<Long> inputId = freezer.freezeLocked(source.orElseThrow());
        if (inputId.isEmpty()) return Optional.empty();
        CoachingInputRepository.CurrentSource current = source.orElseThrow();
        jdbc.sql("""
                INSERT INTO ai_generation_job (user_id,session_id,input_id,job_type,state,max_attempts)
                VALUES (:userId,:sessionId,:inputId,'RUN_COACHING_V1','PENDING',:maxAttempts)
                ON CONFLICT (session_id,job_type) DO NOTHING
                """).param("userId", current.ownerUserId()).param("sessionId", current.sessionId())
                .param("inputId", inputId.orElseThrow()).param("maxAttempts", maxAttempts).update();
        Long retained = jdbc.sql("""
                SELECT input_id FROM ai_generation_job
                WHERE session_id=:sessionId AND job_type='RUN_COACHING_V1'
                """).param("sessionId", current.sessionId()).query(Long.class).optional()
                .orElseThrow(() -> new DataIntegrityViolationException("coaching job conflict row not visible"));
        if (!retained.equals(inputId.orElseThrow())) {
            throw new DataIntegrityViolationException("coaching job immutable input mismatch");
        }
        return Optional.of(retained);
    }
}
