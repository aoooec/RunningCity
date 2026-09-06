package com.runningcity.report.job.service;

import com.runningcity.report.coaching.input.CoachingInputFreezer;
import com.runningcity.report.coaching.input.CoachingInputRepository;
import com.runningcity.report.coaching.activation.CoachingSessionLaneService;
import com.runningcity.report.coaching.config.CoachingJobReadyEvent;
import com.runningcity.report.coaching.config.CoachingWorkerProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

@Service
public class CoachingGenerationJobCreationService {
    private final JdbcClient jdbc;
    private final CoachingInputRepository inputs;
    private final CoachingInputFreezer freezer;
    private final CoachingSessionLaneService lanes;
    private final ApplicationEventPublisher events;
    private final int maxAttempts;

    @Autowired
    public CoachingGenerationJobCreationService(
            JdbcClient jdbc,
            CoachingInputRepository inputs,
            CoachingInputFreezer freezer,
            CoachingSessionLaneService lanes,
            CoachingWorkerProperties properties,
            ApplicationEventPublisher events
    ) {
        this(jdbc, inputs, freezer, lanes, properties.getMaxAttempts(), events);
        properties.validateJobCreation();
    }

    public CoachingGenerationJobCreationService(
            JdbcClient jdbc,
            CoachingInputRepository inputs,
            CoachingInputFreezer freezer,
            CoachingSessionLaneService lanes,
            int maxAttempts
    ) {
        this(jdbc, inputs, freezer, lanes, maxAttempts, ignored -> { });
    }

    CoachingGenerationJobCreationService(
            JdbcClient jdbc,
            CoachingInputRepository inputs,
            CoachingInputFreezer freezer,
            CoachingSessionLaneService lanes,
            int maxAttempts,
            ApplicationEventPublisher events
    ) {
        if (maxAttempts < 1 || maxAttempts > 10) {
            throw new IllegalArgumentException("maxAttempts must be between 1 and 10");
        }
        this.jdbc = jdbc;
        this.inputs = inputs;
        this.freezer = freezer;
        this.lanes = lanes;
        this.events = events;
        this.maxAttempts = maxAttempts;
    }

    @Transactional
    public Optional<Long> createPendingFromSourceSet(long sourceSetId) {
        ProcessingResult result = processSourceSet(sourceSetId);
        return result.jobInputId();
    }

    @Transactional
    public ProcessingResult processSourceSet(long sourceSetId) {
        Optional<CoachingInputRepository.CurrentSource> source = inputs.lockCurrentSource(sourceSetId);
        if (source.isEmpty()) return ProcessingResult.noCandidate();
        Optional<Long> inputId = freezer.freezeLocked(source.orElseThrow());
        if (inputId.isEmpty()) return ProcessingResult.incompleteSource();
        CoachingInputRepository.CurrentSource current = source.orElseThrow();
        if (!lanes.isCoaching(current.sessionId())) {
            return ProcessingResult.inputFrozen(inputId.orElseThrow());
        }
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
        events.publishEvent(new CoachingJobReadyEvent());
        return ProcessingResult.jobReady(retained);
    }

    public record ProcessingResult(Outcome outcome, Optional<Long> inputId,
                                   Optional<Long> jobInputId) {
        static ProcessingResult noCandidate() {
            return new ProcessingResult(Outcome.NO_CANDIDATE, Optional.empty(), Optional.empty());
        }

        static ProcessingResult incompleteSource() {
            return new ProcessingResult(
                    Outcome.INCOMPLETE_SOURCE, Optional.empty(), Optional.empty()
            );
        }

        static ProcessingResult inputFrozen(long inputId) {
            return new ProcessingResult(
                    Outcome.INPUT_FROZEN, Optional.of(inputId), Optional.empty()
            );
        }

        static ProcessingResult jobReady(long inputId) {
            return new ProcessingResult(
                    Outcome.JOB_READY, Optional.of(inputId), Optional.of(inputId)
            );
        }
    }

    public enum Outcome {
        JOB_READY,
        INPUT_FROZEN,
        INCOMPLETE_SOURCE,
        NO_CANDIDATE
    }
}
