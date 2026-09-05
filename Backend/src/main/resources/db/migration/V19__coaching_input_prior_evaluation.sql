ALTER TABLE run_coaching_mission_evaluation
    ADD CONSTRAINT coaching_evaluation_input_identity_uk UNIQUE (
        evaluation_id, owner_user_id, session_id, mission_id,
        evaluator_version, criteria_version, criteria_sha256,
        metric, operator, unit, target_metres, outcome, outcome_reason,
        completion_applied
    );

ALTER TABLE ai_generation_input
    ADD COLUMN prior_evaluation_state VARCHAR(24),
    ADD COLUMN prior_evaluation_id BIGINT,
    ADD COLUMN prior_evaluation_mission_id BIGINT,
    ADD COLUMN prior_evaluator_version VARCHAR(50),
    ADD COLUMN prior_evaluation_criteria_version VARCHAR(50),
    ADD COLUMN prior_evaluation_criteria_sha256 CHAR(64),
    ADD COLUMN prior_evaluation_metric VARCHAR(20),
    ADD COLUMN prior_evaluation_operator VARCHAR(20),
    ADD COLUMN prior_evaluation_unit VARCHAR(20),
    ADD COLUMN prior_evaluation_target_metres BIGINT,
    ADD COLUMN prior_evaluation_outcome VARCHAR(20),
    ADD COLUMN prior_evaluation_reason VARCHAR(30),
    ADD COLUMN prior_evaluation_completion_applied BOOLEAN;

UPDATE ai_generation_input
SET prior_evaluation_state='NOT_APPLICABLE'
WHERE input_kind='RUN_COACHING_V1';

ALTER TABLE ai_generation_input
    DROP CONSTRAINT ai_generation_input_version_chk,
    DROP CONSTRAINT ai_generation_input_payload_keys_chk,
    ADD CONSTRAINT ai_generation_input_version_chk CHECK (
        (input_kind='V1_REPORT_COMPAT' AND schema_version=1)
        OR (input_kind='RUN_COACHING_V1' AND schema_version IN (1, 2))
    ),
    ADD CONSTRAINT ai_generation_input_prior_evaluation_shape_chk CHECK (
        (
            input_kind='V1_REPORT_COMPAT'
            AND prior_evaluation_state IS NULL
            AND prior_evaluation_id IS NULL
            AND prior_evaluation_mission_id IS NULL
            AND prior_evaluator_version IS NULL
            AND prior_evaluation_criteria_version IS NULL
            AND prior_evaluation_criteria_sha256 IS NULL
            AND prior_evaluation_metric IS NULL
            AND prior_evaluation_operator IS NULL
            AND prior_evaluation_unit IS NULL
            AND prior_evaluation_target_metres IS NULL
            AND prior_evaluation_outcome IS NULL
            AND prior_evaluation_reason IS NULL
            AND prior_evaluation_completion_applied IS NULL
        ) OR (
            input_kind='RUN_COACHING_V1'
            AND prior_evaluation_state='NOT_APPLICABLE'
            AND prior_evaluation_id IS NULL
            AND prior_evaluation_mission_id IS NULL
            AND prior_evaluator_version IS NULL
            AND prior_evaluation_criteria_version IS NULL
            AND prior_evaluation_criteria_sha256 IS NULL
            AND prior_evaluation_metric IS NULL
            AND prior_evaluation_operator IS NULL
            AND prior_evaluation_unit IS NULL
            AND prior_evaluation_target_metres IS NULL
            AND prior_evaluation_outcome IS NULL
            AND prior_evaluation_reason IS NULL
            AND prior_evaluation_completion_applied IS NULL
        ) OR (
            input_kind='RUN_COACHING_V1' AND schema_version=2
            AND prior_evaluation_state='EVALUATED'
            AND prior_evaluation_id IS NOT NULL
            AND prior_evaluation_mission_id IS NOT NULL
            AND prior_evaluator_version='RCV2-MISSION-EVALUATOR-001'
            AND prior_evaluation_criteria_version IS NOT NULL
            AND prior_evaluation_criteria_sha256 ~ '^[0-9a-f]{64}$'
            AND prior_evaluation_metric='DISTANCE'
            AND prior_evaluation_operator='GTE'
            AND prior_evaluation_unit='METRES'
            AND prior_evaluation_target_metres > 0
            AND prior_evaluation_outcome IN ('MET','NOT_MET','UNVERIFIABLE')
            AND prior_evaluation_reason IN (
                'TARGET_REACHED','BELOW_TARGET',
                'DISTANCE_MISSING','DISTANCE_INVALID'
            )
            AND prior_evaluation_completion_applied IS NOT NULL
        )
    ),
    ADD CONSTRAINT ai_generation_input_evaluation_fk FOREIGN KEY (
        prior_evaluation_id, user_id, session_id,
        prior_evaluation_mission_id, prior_evaluator_version,
        prior_evaluation_criteria_version, prior_evaluation_criteria_sha256,
        prior_evaluation_metric, prior_evaluation_operator,
        prior_evaluation_unit, prior_evaluation_target_metres,
        prior_evaluation_outcome, prior_evaluation_reason,
        prior_evaluation_completion_applied
    ) REFERENCES run_coaching_mission_evaluation (
        evaluation_id, owner_user_id, session_id, mission_id,
        evaluator_version, criteria_version, criteria_sha256,
        metric, operator, unit, target_metres, outcome, outcome_reason,
        completion_applied
    ) ON DELETE RESTRICT,
    ADD CONSTRAINT ai_generation_input_payload_keys_chk CHECK (
        (
            input_kind='V1_REPORT_COMPAT'
            AND canonical_payload ?& ARRAY[
                'total_distance_m','duration_s','avg_pace_s_per_km',
                'avg_heart_rate_bpm','elevation_gain_m','fitness_level',
                'target_distance_km','resting_heart_rate_bpm'
            ]
            AND canonical_payload - ARRAY[
                'total_distance_m','duration_s','avg_pace_s_per_km',
                'avg_heart_rate_bpm','elevation_gain_m','fitness_level',
                'target_distance_km','resting_heart_rate_bpm'
            ] = '{}'::jsonb
        ) OR (
            input_kind='RUN_COACHING_V1' AND schema_version=1
            AND canonical_payload ?& ARRAY[
                'anchor','current','envelope','input_kind',
                'profile_goal','reflection','schema_version'
            ]
            AND canonical_payload - ARRAY[
                'anchor','current','envelope','input_kind',
                'profile_goal','reflection','schema_version'
            ] = '{}'::jsonb
        ) OR (
            input_kind='RUN_COACHING_V1' AND schema_version=2
            AND canonical_payload ?& ARRAY[
                'anchor','current','envelope','input_kind','prior_evaluation',
                'profile_goal','reflection','schema_version'
            ]
            AND canonical_payload - ARRAY[
                'anchor','current','envelope','input_kind','prior_evaluation',
                'profile_goal','reflection','schema_version'
            ] = '{}'::jsonb
            AND jsonb_typeof(canonical_payload->'prior_evaluation')='object'
            AND (canonical_payload->'prior_evaluation') ?& ARRAY[
                'completion_applied','criteria_sha256','criteria_version',
                'evaluation_id','evaluator_version','metric','mission_id',
                'operator','outcome','reason','state','target_metres','unit'
            ]
            AND (canonical_payload->'prior_evaluation') - ARRAY[
                'completion_applied','criteria_sha256','criteria_version',
                'evaluation_id','evaluator_version','metric','mission_id',
                'operator','outcome','reason','state','target_metres','unit'
            ] = '{}'::jsonb
            AND canonical_payload->>'schema_version'='2'
            AND canonical_payload->'prior_evaluation'->>'state'=
                prior_evaluation_state
            AND canonical_payload->'prior_evaluation'->>'evaluation_id'
                IS NOT DISTINCT FROM prior_evaluation_id::text
            AND canonical_payload->'prior_evaluation'->>'mission_id'
                IS NOT DISTINCT FROM prior_evaluation_mission_id::text
            AND canonical_payload->'prior_evaluation'->>'evaluator_version'
                IS NOT DISTINCT FROM prior_evaluator_version
            AND canonical_payload->'prior_evaluation'->>'criteria_version'
                IS NOT DISTINCT FROM prior_evaluation_criteria_version
            AND canonical_payload->'prior_evaluation'->>'criteria_sha256'
                IS NOT DISTINCT FROM prior_evaluation_criteria_sha256
            AND canonical_payload->'prior_evaluation'->>'metric'
                IS NOT DISTINCT FROM prior_evaluation_metric
            AND canonical_payload->'prior_evaluation'->>'operator'
                IS NOT DISTINCT FROM prior_evaluation_operator
            AND canonical_payload->'prior_evaluation'->>'unit'
                IS NOT DISTINCT FROM prior_evaluation_unit
            AND canonical_payload->'prior_evaluation'->>'target_metres'
                IS NOT DISTINCT FROM prior_evaluation_target_metres::text
            AND canonical_payload->'prior_evaluation'->>'outcome'
                IS NOT DISTINCT FROM prior_evaluation_outcome
            AND canonical_payload->'prior_evaluation'->>'reason'
                IS NOT DISTINCT FROM prior_evaluation_reason
            AND canonical_payload->'prior_evaluation'->>'completion_applied'
                IS NOT DISTINCT FROM prior_evaluation_completion_applied::text
        )
    );

ALTER TABLE ai_generation_attempt
    DROP CONSTRAINT ai_generation_attempt_provider_audit_chk,
    ADD CONSTRAINT ai_generation_attempt_provider_audit_chk CHECK (
        (
            provider_request_schema_version IS NULL
            AND provider_prompt_version IS NULL
            AND provider_request_sha256 IS NULL
        ) OR (
            provider_request_schema_version='1'
            AND provider_prompt_version='RUN_COACHING_PROMPT_V1'
            AND provider_request_sha256 ~ '^[0-9a-f]{64}$'
        ) OR (
            provider_request_schema_version='2'
            AND provider_prompt_version='RUN_COACHING_PROMPT_V2'
            AND provider_request_sha256 ~ '^[0-9a-f]{64}$'
        )
    );

ALTER TABLE ai_generation_input
    ADD CONSTRAINT ai_generation_input_coaching_nested_keys_chk CHECK (
        input_kind <> 'RUN_COACHING_V1'
        OR (
            jsonb_typeof(canonical_payload->'anchor')='object'
            AND jsonb_typeof(canonical_payload->'current')='object'
            AND jsonb_typeof(canonical_payload->'envelope')='object'
            AND jsonb_typeof(canonical_payload->'reflection')='object'
            AND canonical_payload->>'input_kind'='RUN_COACHING_V1'
            AND canonical_payload->>'profile_goal'='NOT_APPLICABLE'
            AND (canonical_payload->'anchor') ?& ARRAY[
                'distance_metres','distance_snapshot_contract_version',
                'distance_snapshot_id','run_started_at_epoch_micros',
                'source_finish_schema_version','source_finish_sha256',
                'source_session_id','state'
            ]
            AND (canonical_payload->'anchor') - ARRAY[
                'distance_metres','distance_snapshot_contract_version',
                'distance_snapshot_id','run_started_at_epoch_micros',
                'source_finish_schema_version','source_finish_sha256',
                'source_session_id','state'
            ]='{}'::jsonb
            AND (canonical_payload->'current') ?& ARRAY[
                'distance_metres','distance_reason',
                'distance_snapshot_contract_version','distance_snapshot_id',
                'distance_status','readiness_contract_version',
                'reflection_terminal_at_epoch_micros',
                'run_started_at_epoch_micros','source_finish_schema_version',
                'source_finish_sha256','source_session_id','source_set_id'
            ]
            AND (canonical_payload->'current') - ARRAY[
                'distance_metres','distance_reason',
                'distance_snapshot_contract_version','distance_snapshot_id',
                'distance_status','readiness_contract_version',
                'reflection_terminal_at_epoch_micros',
                'run_started_at_epoch_micros','source_finish_schema_version',
                'source_finish_sha256','source_session_id','source_set_id'
            ]='{}'::jsonb
            AND (canonical_payload->'envelope') ?& ARRAY[
                'decision_kind','direction','inclusive_lower_bound_metres',
                'inclusive_upper_bound_metres','metric','no_proposal_reason',
                'operator','policy_version','target_grid_metres','unit'
            ]
            AND (canonical_payload->'envelope') - ARRAY[
                'decision_kind','direction','inclusive_lower_bound_metres',
                'inclusive_upper_bound_metres','metric','no_proposal_reason',
                'operator','policy_version','target_grid_metres','unit'
            ]='{}'::jsonb
            AND (canonical_payload->'reflection') ?& ARRAY[
                'perceived_effort','satisfaction','terminal_reason',
                'updated_at_epoch_micros','version_no'
            ]
            AND (canonical_payload->'reflection') - ARRAY[
                'perceived_effort','satisfaction','terminal_reason',
                'updated_at_epoch_micros','version_no'
            ]='{}'::jsonb
        )
    );
