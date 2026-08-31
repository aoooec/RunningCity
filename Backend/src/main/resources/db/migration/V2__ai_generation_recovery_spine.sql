CREATE TABLE ai_generation_input (
    input_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(user_id) ON DELETE RESTRICT,
    session_id BIGINT NOT NULL REFERENCES run_session(session_id) ON DELETE CASCADE,
    input_kind VARCHAR(40) NOT NULL,
    schema_version INTEGER NOT NULL,
    canonical_payload JSONB NOT NULL,
    canonical_sha256 CHAR(64) NOT NULL,
    input_frozen_at TIMESTAMPTZ(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ai_generation_input_kind_chk
        CHECK (input_kind IN ('V1_REPORT_COMPAT')),
    CONSTRAINT ai_generation_input_version_chk CHECK (schema_version = 1),
    CONSTRAINT ai_generation_input_sha_chk
        CHECK (canonical_sha256 ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ai_generation_input_payload_type_chk
        CHECK (jsonb_typeof(canonical_payload) = 'object'),
    CONSTRAINT ai_generation_input_payload_keys_chk CHECK (
        canonical_payload ?& ARRAY[
            'total_distance_m', 'duration_s', 'avg_pace_s_per_km',
            'avg_heart_rate_bpm', 'elevation_gain_m', 'fitness_level',
            'target_distance_km', 'resting_heart_rate_bpm'
        ]
        AND canonical_payload - ARRAY[
            'total_distance_m', 'duration_s', 'avg_pace_s_per_km',
            'avg_heart_rate_bpm', 'elevation_gain_m', 'fitness_level',
            'target_distance_km', 'resting_heart_rate_bpm'
        ] = '{}'::jsonb
    ),
    CONSTRAINT ai_generation_input_session_kind_uk
        UNIQUE (session_id, input_kind)
);

CREATE TABLE ai_generation_job (
    job_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    user_id BIGINT NOT NULL REFERENCES users(user_id) ON DELETE RESTRICT,
    session_id BIGINT NOT NULL REFERENCES run_session(session_id) ON DELETE CASCADE,
    input_id BIGINT NOT NULL REFERENCES ai_generation_input(input_id) ON DELETE RESTRICT,
    job_type VARCHAR(40) NOT NULL,
    state VARCHAR(32) NOT NULL,
    attempt_count INTEGER NOT NULL DEFAULT 0,
    max_attempts INTEGER NOT NULL,
    next_attempt_at TIMESTAMPTZ(6),
    lease_owner VARCHAR(120),
    lease_expires_at TIMESTAMPTZ(6),
    last_error_code VARCHAR(80),
    completed_at TIMESTAMPTZ(6),
    created_at TIMESTAMPTZ(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ai_generation_job_type_chk
        CHECK (job_type IN ('RUN_REPORT_COMPAT')),
    CONSTRAINT ai_generation_job_state_chk CHECK (state IN (
        'WAITING_FOR_INPUTS', 'PENDING', 'PROCESSING',
        'SUCCEEDED', 'FAILED_RETRYABLE', 'FAILED_FINAL'
    )),
    CONSTRAINT ai_generation_job_attempts_chk
        CHECK (max_attempts BETWEEN 1 AND 10
            AND attempt_count BETWEEN 0 AND max_attempts),
    CONSTRAINT ai_generation_job_lease_chk CHECK (
        (state = 'PROCESSING' AND lease_owner IS NOT NULL AND lease_expires_at IS NOT NULL)
        OR (state <> 'PROCESSING' AND lease_owner IS NULL AND lease_expires_at IS NULL)
    ),
    CONSTRAINT ai_generation_job_retry_chk CHECK (
        state <> 'FAILED_RETRYABLE'
        OR (last_error_code IS NOT NULL AND next_attempt_at IS NOT NULL)
    ),
    CONSTRAINT ai_generation_job_completion_chk CHECK (
        (state IN ('SUCCEEDED', 'FAILED_FINAL') AND completed_at IS NOT NULL)
        OR (state NOT IN ('SUCCEEDED', 'FAILED_FINAL') AND completed_at IS NULL)
    ),
    CONSTRAINT ai_generation_job_session_type_uk UNIQUE (session_id, job_type),
    CONSTRAINT ai_generation_job_input_uk UNIQUE (input_id)
);

CREATE INDEX ai_generation_job_ready_idx
    ON ai_generation_job (next_attempt_at, job_id)
    WHERE state IN ('PENDING', 'FAILED_RETRYABLE');
CREATE INDEX ai_generation_job_expired_lease_idx
    ON ai_generation_job (lease_expires_at, job_id)
    WHERE state = 'PROCESSING';

CREATE TABLE ai_generation_attempt (
    attempt_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    job_id BIGINT NOT NULL REFERENCES ai_generation_job(job_id) ON DELETE CASCADE,
    input_id BIGINT NOT NULL REFERENCES ai_generation_input(input_id) ON DELETE RESTRICT,
    attempt_no INTEGER NOT NULL,
    input_schema_version INTEGER NOT NULL,
    input_sha256 CHAR(64) NOT NULL,
    worker_id VARCHAR(120) NOT NULL,
    provider_call_count SMALLINT NOT NULL DEFAULT 0,
    provider_call_started_at TIMESTAMPTZ(6),
    outcome VARCHAR(32),
    error_code VARCHAR(80),
    started_at TIMESTAMPTZ(6) NOT NULL,
    finished_at TIMESTAMPTZ(6),
    CONSTRAINT ai_generation_attempt_number_chk CHECK (attempt_no > 0),
    CONSTRAINT ai_generation_attempt_sha_chk
        CHECK (input_sha256 ~ '^[0-9a-f]{64}$'),
    CONSTRAINT ai_generation_attempt_call_count_chk
        CHECK (provider_call_count IN (0, 1)),
    CONSTRAINT ai_generation_attempt_call_started_chk CHECK (
        (provider_call_count = 0 AND provider_call_started_at IS NULL)
        OR (provider_call_count = 1 AND provider_call_started_at IS NOT NULL)
    ),
    CONSTRAINT ai_generation_attempt_outcome_chk CHECK (
        outcome IS NULL OR outcome IN (
            'SUCCEEDED', 'FAILED_RETRYABLE', 'FAILED_FINAL', 'LEASE_EXPIRED'
        )
    ),
    CONSTRAINT ai_generation_attempt_finished_chk CHECK (
        (outcome IS NULL AND finished_at IS NULL)
        OR (outcome IS NOT NULL AND finished_at IS NOT NULL)
    ),
    CONSTRAINT ai_generation_attempt_job_number_uk UNIQUE (job_id, attempt_no)
);
