ALTER TABLE ai_generation_input
    DROP CONSTRAINT ai_generation_input_kind_chk,
    DROP CONSTRAINT ai_generation_input_payload_keys_chk,
    ADD COLUMN canonical_payload_text TEXT,
    ADD COLUMN current_source_set_id BIGINT,
    ADD COLUMN current_run_started_at timestamptz,
    ADD COLUMN current_source_finish_schema_version SMALLINT,
    ADD COLUMN current_source_finish_sha256 CHAR(64),
    ADD COLUMN current_distance_snapshot_id BIGINT,
    ADD COLUMN current_distance_snapshot_contract_version VARCHAR(40),
    ADD COLUMN current_distance_status VARCHAR(20),
    ADD COLUMN current_distance_reason VARCHAR(30),
    ADD COLUMN current_distance_metres BIGINT,
    ADD COLUMN current_reflection_terminal_reason TEXT,
    ADD COLUMN current_reflection_terminal_at timestamptz,
    ADD COLUMN current_reflection_version_no INTEGER,
    ADD COLUMN current_reflection_updated_at timestamptz,
    ADD COLUMN current_perceived_effort SMALLINT,
    ADD COLUMN current_satisfaction SMALLINT,
    ADD COLUMN current_readiness_contract_version VARCHAR(50),
    ADD COLUMN prior_anchor_state VARCHAR(32),
    ADD COLUMN prior_anchor_source_session_id BIGINT,
    ADD COLUMN prior_anchor_run_started_at timestamptz,
    ADD COLUMN prior_anchor_source_finish_schema_version SMALLINT,
    ADD COLUMN prior_anchor_source_finish_sha256 CHAR(64),
    ADD COLUMN prior_anchor_distance_snapshot_id BIGINT,
    ADD COLUMN prior_anchor_distance_snapshot_contract_version VARCHAR(40),
    ADD COLUMN prior_anchor_distance_metres BIGINT;

ALTER TABLE coaching_generation_source_set
    ADD CONSTRAINT coaching_source_set_input_identity_uk UNIQUE (
        source_set_id,
        owner_user_id,
        session_id,
        source_finish_schema_version,
        source_finish_sha256,
        distance_snapshot_id,
        distance_snapshot_contract_version,
        readiness_contract_version
    );

ALTER TABLE run_session
    ADD CONSTRAINT run_session_coaching_input_identity_uk UNIQUE (
        session_id,
        user_id,
        start_time,
        finish_payload_schema_version,
        finish_payload_sha256,
        reflection_terminal_reason,
        reflection_terminal_at
    );

ALTER TABLE run_reflection_version
    ADD CONSTRAINT run_reflection_version_input_value_uk UNIQUE (
        session_id,
        version_no,
        updated_at,
        perceived_effort,
        satisfaction
    );

ALTER TABLE ai_generation_input
    ADD CONSTRAINT ai_generation_input_kind_chk CHECK (
        input_kind IN ('V1_REPORT_COMPAT', 'RUN_COACHING_V1')
    ),
    ADD CONSTRAINT ai_generation_input_payload_keys_chk CHECK (
        (
            input_kind = 'V1_REPORT_COMPAT'
            AND canonical_payload ?& ARRAY[
                'total_distance_m', 'duration_s', 'avg_pace_s_per_km',
                'avg_heart_rate_bpm', 'elevation_gain_m', 'fitness_level',
                'target_distance_km', 'resting_heart_rate_bpm'
            ]
            AND canonical_payload - ARRAY[
                'total_distance_m', 'duration_s', 'avg_pace_s_per_km',
                'avg_heart_rate_bpm', 'elevation_gain_m', 'fitness_level',
                'target_distance_km', 'resting_heart_rate_bpm'
            ] = '{}'::jsonb
        )
        OR (
            input_kind = 'RUN_COACHING_V1'
            AND canonical_payload ?& ARRAY[
                'anchor', 'current', 'envelope', 'input_kind',
                'profile_goal', 'reflection', 'schema_version'
            ]
            AND canonical_payload - ARRAY[
                'anchor', 'current', 'envelope', 'input_kind',
                'profile_goal', 'reflection', 'schema_version'
            ] = '{}'::jsonb
            AND jsonb_typeof(canonical_payload->'anchor') = 'object'
            AND jsonb_typeof(canonical_payload->'current') = 'object'
            AND jsonb_typeof(canonical_payload->'envelope') = 'object'
            AND jsonb_typeof(canonical_payload->'reflection') = 'object'
            AND canonical_payload->>'input_kind' = 'RUN_COACHING_V1'
            AND canonical_payload->>'profile_goal' = 'NOT_APPLICABLE'
            AND canonical_payload->>'schema_version' = '1'
            AND (canonical_payload->'anchor') ?& ARRAY[
                'distance_metres', 'distance_snapshot_contract_version',
                'distance_snapshot_id', 'run_started_at_epoch_micros',
                'source_finish_schema_version', 'source_finish_sha256',
                'source_session_id', 'state'
            ]
            AND (canonical_payload->'anchor') - ARRAY[
                'distance_metres', 'distance_snapshot_contract_version',
                'distance_snapshot_id', 'run_started_at_epoch_micros',
                'source_finish_schema_version', 'source_finish_sha256',
                'source_session_id', 'state'
            ] = '{}'::jsonb
            AND (canonical_payload->'current') ?& ARRAY[
                'distance_metres', 'distance_reason',
                'distance_snapshot_contract_version', 'distance_snapshot_id',
                'distance_status', 'readiness_contract_version',
                'reflection_terminal_at_epoch_micros',
                'run_started_at_epoch_micros', 'source_finish_schema_version',
                'source_finish_sha256', 'source_session_id', 'source_set_id'
            ]
            AND (canonical_payload->'current') - ARRAY[
                'distance_metres', 'distance_reason',
                'distance_snapshot_contract_version', 'distance_snapshot_id',
                'distance_status', 'readiness_contract_version',
                'reflection_terminal_at_epoch_micros',
                'run_started_at_epoch_micros', 'source_finish_schema_version',
                'source_finish_sha256', 'source_session_id', 'source_set_id'
            ] = '{}'::jsonb
            AND (canonical_payload->'envelope') ?& ARRAY[
                'decision_kind', 'direction', 'inclusive_lower_bound_metres',
                'inclusive_upper_bound_metres', 'metric',
                'no_proposal_reason', 'operator', 'policy_version',
                'target_grid_metres', 'unit'
            ]
            AND (canonical_payload->'envelope') - ARRAY[
                'decision_kind', 'direction', 'inclusive_lower_bound_metres',
                'inclusive_upper_bound_metres', 'metric',
                'no_proposal_reason', 'operator', 'policy_version',
                'target_grid_metres', 'unit'
            ] = '{}'::jsonb
            AND (canonical_payload->'reflection') ?& ARRAY[
                'perceived_effort', 'satisfaction', 'terminal_reason',
                'updated_at_epoch_micros', 'version_no'
            ]
            AND (canonical_payload->'reflection') - ARRAY[
                'perceived_effort', 'satisfaction', 'terminal_reason',
                'updated_at_epoch_micros', 'version_no'
            ] = '{}'::jsonb
        )
    ),
    ADD CONSTRAINT ai_generation_input_coaching_columns_chk CHECK (
        (
            input_kind = 'V1_REPORT_COMPAT'
            AND canonical_payload_text IS NULL
            AND current_source_set_id IS NULL
            AND current_run_started_at IS NULL
            AND current_source_finish_schema_version IS NULL
            AND current_source_finish_sha256 IS NULL
            AND current_distance_snapshot_id IS NULL
            AND current_distance_snapshot_contract_version IS NULL
            AND current_distance_status IS NULL
            AND current_distance_reason IS NULL
            AND current_distance_metres IS NULL
            AND current_reflection_terminal_reason IS NULL
            AND current_reflection_terminal_at IS NULL
            AND current_reflection_version_no IS NULL
            AND current_reflection_updated_at IS NULL
            AND current_perceived_effort IS NULL
            AND current_satisfaction IS NULL
            AND current_readiness_contract_version IS NULL
            AND prior_anchor_state IS NULL
            AND prior_anchor_source_session_id IS NULL
            AND prior_anchor_run_started_at IS NULL
            AND prior_anchor_source_finish_schema_version IS NULL
            AND prior_anchor_source_finish_sha256 IS NULL
            AND prior_anchor_distance_snapshot_id IS NULL
            AND prior_anchor_distance_snapshot_contract_version IS NULL
            AND prior_anchor_distance_metres IS NULL
        )
        OR (
            input_kind = 'RUN_COACHING_V1'
            AND canonical_payload_text IS NOT NULL
            AND canonical_payload_text::jsonb = canonical_payload
            AND current_source_set_id IS NOT NULL
            AND current_run_started_at IS NOT NULL
            AND current_source_finish_schema_version = 1
            AND current_source_finish_sha256 ~ '^[0-9a-f]{64}$'
            AND current_distance_snapshot_id IS NOT NULL
            AND current_distance_snapshot_contract_version =
                'RCV2-DISTANCE-SNAPSHOT-001'
            AND current_reflection_terminal_reason IS NOT NULL
            AND current_reflection_terminal_at IS NOT NULL
            AND current_readiness_contract_version =
                'RCV2-COACHING-READINESS-001'
            AND prior_anchor_state IS NOT NULL
        )
    ),
    ADD CONSTRAINT ai_generation_input_current_distance_chk CHECK (
        input_kind <> 'RUN_COACHING_V1'
        OR (
            (
                current_distance_status = 'AVAILABLE'
                AND current_distance_reason = 'NONE'
                AND current_distance_metres IS NOT NULL
                AND current_distance_metres >= 0
            )
            OR (
                current_distance_status = 'MISSING'
                AND current_distance_reason = 'SOURCE_MISSING'
                AND current_distance_metres IS NULL
            )
            OR (
                current_distance_status = 'INVALID'
                AND current_distance_reason IN (
                    'NON_FINITE', 'NEGATIVE', 'OUT_OF_RANGE'
                )
                AND current_distance_metres IS NULL
            )
        )
    ),
    ADD CONSTRAINT ai_generation_input_current_reflection_chk CHECK (
        input_kind <> 'RUN_COACHING_V1'
        OR (
            (
                current_reflection_terminal_reason = 'SUBMITTED'
                AND current_reflection_version_no = 1
                AND current_reflection_updated_at = current_reflection_terminal_at
                AND current_perceived_effort BETWEEN 1 AND 5
                AND current_satisfaction BETWEEN 1 AND 3
            )
            OR (
                current_reflection_terminal_reason IN (
                    'SKIPPED_BY_USER', 'TIMED_OUT'
                )
                AND current_reflection_version_no IS NULL
                AND current_reflection_updated_at IS NULL
                AND current_perceived_effort IS NULL
                AND current_satisfaction IS NULL
            )
        )
    ),
    ADD CONSTRAINT ai_generation_input_prior_anchor_chk CHECK (
        input_kind <> 'RUN_COACHING_V1'
        OR (
            (
                prior_anchor_state = 'SELECTED'
                AND prior_anchor_source_session_id IS NOT NULL
                AND prior_anchor_run_started_at IS NOT NULL
                AND prior_anchor_source_finish_schema_version = 1
                AND prior_anchor_source_finish_sha256 ~ '^[0-9a-f]{64}$'
                AND prior_anchor_distance_snapshot_id IS NOT NULL
                AND prior_anchor_distance_snapshot_contract_version =
                    'RCV2-DISTANCE-SNAPSHOT-001'
                AND prior_anchor_distance_metres IS NOT NULL
                AND prior_anchor_distance_metres >= 0
            )
            OR (
                prior_anchor_state IN ('NOT_APPLICABLE', 'NONE_IN_WINDOW')
                AND prior_anchor_source_session_id IS NULL
                AND prior_anchor_run_started_at IS NULL
                AND prior_anchor_source_finish_schema_version IS NULL
                AND prior_anchor_source_finish_sha256 IS NULL
                AND prior_anchor_distance_snapshot_id IS NULL
                AND prior_anchor_distance_snapshot_contract_version IS NULL
                AND prior_anchor_distance_metres IS NULL
            )
        )
    ),
    ADD CONSTRAINT ai_generation_input_current_source_set_uk
        UNIQUE (current_source_set_id),
    ADD CONSTRAINT ai_generation_input_current_source_set_fk FOREIGN KEY (
        current_source_set_id,
        user_id,
        session_id,
        current_source_finish_schema_version,
        current_source_finish_sha256,
        current_distance_snapshot_id,
        current_distance_snapshot_contract_version,
        current_readiness_contract_version
    ) REFERENCES coaching_generation_source_set (
        source_set_id,
        owner_user_id,
        session_id,
        source_finish_schema_version,
        source_finish_sha256,
        distance_snapshot_id,
        distance_snapshot_contract_version,
        readiness_contract_version
    ) ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED,
    ADD CONSTRAINT ai_generation_input_current_run_fk FOREIGN KEY (
        session_id,
        user_id,
        current_run_started_at,
        current_source_finish_schema_version,
        current_source_finish_sha256,
        current_reflection_terminal_reason,
        current_reflection_terminal_at
    ) REFERENCES run_session (
        session_id,
        user_id,
        start_time,
        finish_payload_schema_version,
        finish_payload_sha256,
        reflection_terminal_reason,
        reflection_terminal_at
    ) ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED,
    ADD CONSTRAINT ai_generation_input_current_snapshot_fk FOREIGN KEY (
        current_distance_snapshot_id,
        session_id,
        user_id,
        current_source_finish_schema_version,
        current_source_finish_sha256,
        current_distance_snapshot_contract_version
    ) REFERENCES run_distance_analysis_snapshot (
        analysis_snapshot_id,
        source_session_id,
        owner_user_id,
        source_finish_schema_version,
        source_finish_sha256,
        snapshot_contract_version
    ) ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED,
    ADD CONSTRAINT ai_generation_input_current_reflection_fk FOREIGN KEY (
        session_id,
        current_reflection_version_no,
        current_reflection_updated_at,
        current_perceived_effort,
        current_satisfaction
    ) REFERENCES run_reflection_version (
        session_id,
        version_no,
        updated_at,
        perceived_effort,
        satisfaction
    ) ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED,
    ADD CONSTRAINT ai_generation_input_prior_anchor_fk FOREIGN KEY (
        prior_anchor_distance_snapshot_id,
        prior_anchor_source_session_id,
        user_id,
        prior_anchor_source_finish_schema_version,
        prior_anchor_source_finish_sha256,
        prior_anchor_distance_snapshot_contract_version
    ) REFERENCES run_distance_analysis_snapshot (
        analysis_snapshot_id,
        source_session_id,
        owner_user_id,
        source_finish_schema_version,
        source_finish_sha256,
        snapshot_contract_version
    ) ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED;

CREATE FUNCTION reject_run_coaching_input_update()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.input_kind = 'RUN_COACHING_V1'
       OR NEW.input_kind = 'RUN_COACHING_V1' THEN
        RAISE EXCEPTION 'run coaching inputs are immutable'
            USING ERRCODE = '55000';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_reject_run_coaching_input_update
    BEFORE UPDATE ON ai_generation_input
    FOR EACH ROW EXECUTE FUNCTION reject_run_coaching_input_update();

COMMENT ON COLUMN ai_generation_input.canonical_payload_text IS
    'Exact UTF-8 canonical JSON for RUN_COACHING_V1; hash this text, never jsonb rendering';
COMMENT ON COLUMN ai_generation_input.prior_anchor_state IS
    'RUN_COACHING_V1 only: NOT_APPLICABLE, NONE_IN_WINDOW, or SELECTED';
