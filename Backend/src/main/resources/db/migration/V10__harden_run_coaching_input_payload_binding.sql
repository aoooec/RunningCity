ALTER TABLE ai_generation_input
    DROP CONSTRAINT ai_generation_input_current_source_set_uk,
    ADD COLUMN envelope_policy_version VARCHAR(50),
    ADD COLUMN envelope_decision_kind VARCHAR(20),
    ADD COLUMN envelope_direction VARCHAR(30),
    ADD COLUMN envelope_metric VARCHAR(20),
    ADD COLUMN envelope_unit VARCHAR(20),
    ADD COLUMN envelope_operator VARCHAR(20),
    ADD COLUMN envelope_target_grid_metres BIGINT,
    ADD COLUMN envelope_lower_bound_metres BIGINT,
    ADD COLUMN envelope_upper_bound_metres BIGINT,
    ADD COLUMN envelope_no_proposal_reason VARCHAR(40),
    ADD COLUMN profile_goal_state VARCHAR(30);

ALTER TABLE run_session
    ADD CONSTRAINT run_session_coaching_anchor_start_uk UNIQUE (
        session_id,
        user_id,
        start_time
    );

ALTER TABLE run_distance_analysis_snapshot
    ADD CONSTRAINT run_distance_snapshot_input_outcome_uk UNIQUE (
        analysis_snapshot_id,
        source_session_id,
        owner_user_id,
        source_finish_schema_version,
        source_finish_sha256,
        snapshot_contract_version,
        status,
        reason
    ),
    ADD CONSTRAINT run_distance_snapshot_anchor_value_uk UNIQUE (
        analysis_snapshot_id,
        source_session_id,
        owner_user_id,
        source_finish_schema_version,
        source_finish_sha256,
        snapshot_contract_version,
        canonical_metres
    ),
    ADD CONSTRAINT run_distance_snapshot_current_value_uk UNIQUE (
        analysis_snapshot_id,
        source_session_id,
        owner_user_id,
        source_finish_schema_version,
        source_finish_sha256,
        snapshot_contract_version,
        status,
        reason,
        canonical_metres
    );

ALTER TABLE ai_generation_input
    ADD CONSTRAINT ai_generation_input_envelope_columns_chk CHECK ((
        (
            input_kind = 'V1_REPORT_COMPAT'
            AND envelope_policy_version IS NULL
            AND envelope_decision_kind IS NULL
            AND envelope_direction IS NULL
            AND envelope_metric IS NULL
            AND envelope_unit IS NULL
            AND envelope_operator IS NULL
            AND envelope_target_grid_metres IS NULL
            AND envelope_lower_bound_metres IS NULL
            AND envelope_upper_bound_metres IS NULL
            AND envelope_no_proposal_reason IS NULL
            AND profile_goal_state IS NULL
        )
        OR (
            input_kind = 'RUN_COACHING_V1'
            AND envelope_policy_version = 'RCV2-DISTANCE-ENVELOPE-001'
            AND envelope_decision_kind IN ('ENVELOPE', 'REPORT_ONLY')
            AND envelope_metric = 'DISTANCE'
            AND envelope_unit = 'METRES'
            AND envelope_operator = 'GTE'
            AND envelope_target_grid_metres = 100
            AND profile_goal_state = 'NOT_APPLICABLE'
            AND (
                (
                    envelope_decision_kind = 'ENVELOPE'
                    AND envelope_direction IN (
                        'INCREASE_ALLOWED', 'MAINTAIN_ONLY',
                        'REDUCE_OR_MAINTAIN'
                    )
                    AND envelope_lower_bound_metres IS NOT NULL
                    AND envelope_upper_bound_metres IS NOT NULL
                    AND envelope_lower_bound_metres <= envelope_upper_bound_metres
                    AND envelope_lower_bound_metres % 100 = 0
                    AND envelope_upper_bound_metres % 100 = 0
                    AND envelope_no_proposal_reason IS NULL
                )
                OR (
                    envelope_decision_kind = 'REPORT_ONLY'
                    AND envelope_direction = 'NOT_APPLICABLE'
                    AND envelope_lower_bound_metres IS NULL
                    AND envelope_upper_bound_metres IS NULL
                    AND envelope_no_proposal_reason IN (
                        'DISTANCE_MISSING', 'DISTANCE_INVALID',
                        'BASELINE_BELOW_PRODUCT_MIN',
                        'BASELINE_ABOVE_PRODUCT_MAX', 'NO_TARGET_ON_GRID'
                    )
                )
            )
        )
    ) IS TRUE),
    ADD CONSTRAINT ai_generation_input_run_required_chk CHECK ((
        input_kind <> 'RUN_COACHING_V1'
        OR (
            current_distance_status IS NOT NULL
            AND current_distance_reason IS NOT NULL
            AND current_reflection_terminal_reason IS NOT NULL
            AND current_reflection_terminal_at IS NOT NULL
            AND canonical_payload_text IS NOT NULL
            AND current_source_set_id IS NOT NULL
            AND current_run_started_at IS NOT NULL
            AND current_readiness_contract_version IS NOT NULL
            AND prior_anchor_state IS NOT NULL
        )
    ) IS TRUE),
    ADD CONSTRAINT ai_generation_input_payload_binding_chk CHECK ((
        input_kind <> 'RUN_COACHING_V1'
        OR (
            canonical_payload #>> '{current,source_set_id}' = current_source_set_id::text
            AND canonical_payload #>> '{input_kind}' = input_kind
            AND (canonical_payload #>> '{schema_version}')::integer = schema_version
            AND canonical_payload #>> '{current,source_session_id}' = session_id::text
            AND canonical_payload #>> '{current,source_finish_schema_version}' =
                current_source_finish_schema_version::text
            AND canonical_payload #>> '{current,source_finish_sha256}' =
                current_source_finish_sha256
            AND canonical_payload #>> '{current,distance_snapshot_id}' =
                current_distance_snapshot_id::text
            AND canonical_payload #>> '{current,distance_snapshot_contract_version}' =
                current_distance_snapshot_contract_version
            AND canonical_payload #>> '{current,distance_status}' = current_distance_status
            AND canonical_payload #>> '{current,distance_reason}' = current_distance_reason
            AND (canonical_payload #>> '{current,distance_metres}')::bigint
                IS NOT DISTINCT FROM current_distance_metres
            AND canonical_payload #>> '{current,readiness_contract_version}' =
                current_readiness_contract_version
            AND (canonical_payload #>> '{current,run_started_at_epoch_micros}')::bigint =
                (extract(epoch FROM current_run_started_at) * 1000000)::bigint
            AND canonical_payload #>> '{reflection,terminal_reason}' =
                current_reflection_terminal_reason
            AND (canonical_payload #>> '{current,reflection_terminal_at_epoch_micros}')::bigint =
                (extract(epoch FROM current_reflection_terminal_at) * 1000000)::bigint
            AND (canonical_payload #>> '{reflection,version_no}')::integer
                IS NOT DISTINCT FROM current_reflection_version_no
            AND (canonical_payload #>> '{reflection,updated_at_epoch_micros}')::bigint
                IS NOT DISTINCT FROM CASE
                    WHEN current_reflection_updated_at IS NULL THEN NULL
                    ELSE (extract(epoch FROM current_reflection_updated_at) * 1000000)::bigint
                END
            AND (canonical_payload #>> '{reflection,perceived_effort}')::smallint
                IS NOT DISTINCT FROM current_perceived_effort
            AND (canonical_payload #>> '{reflection,satisfaction}')::smallint
                IS NOT DISTINCT FROM current_satisfaction
            AND canonical_payload #>> '{anchor,state}' = prior_anchor_state
            AND (canonical_payload #>> '{anchor,source_session_id}')::bigint
                IS NOT DISTINCT FROM prior_anchor_source_session_id
            AND (canonical_payload #>> '{anchor,run_started_at_epoch_micros}')::bigint
                IS NOT DISTINCT FROM CASE
                    WHEN prior_anchor_run_started_at IS NULL THEN NULL
                    ELSE (extract(epoch FROM prior_anchor_run_started_at) * 1000000)::bigint
                END
            AND canonical_payload #>> '{anchor,source_finish_schema_version}'
                IS NOT DISTINCT FROM prior_anchor_source_finish_schema_version::text
            AND canonical_payload #>> '{anchor,source_finish_sha256}'
                IS NOT DISTINCT FROM prior_anchor_source_finish_sha256
            AND (canonical_payload #>> '{anchor,distance_snapshot_id}')::bigint
                IS NOT DISTINCT FROM prior_anchor_distance_snapshot_id
            AND canonical_payload #>> '{anchor,distance_snapshot_contract_version}'
                IS NOT DISTINCT FROM prior_anchor_distance_snapshot_contract_version
            AND (canonical_payload #>> '{anchor,distance_metres}')::bigint
                IS NOT DISTINCT FROM prior_anchor_distance_metres
            AND canonical_payload #>> '{envelope,policy_version}' = envelope_policy_version
            AND canonical_payload #>> '{envelope,decision_kind}' = envelope_decision_kind
            AND canonical_payload #>> '{envelope,direction}' = envelope_direction
            AND canonical_payload #>> '{envelope,metric}' = envelope_metric
            AND canonical_payload #>> '{envelope,unit}' = envelope_unit
            AND canonical_payload #>> '{envelope,operator}' = envelope_operator
            AND (canonical_payload #>> '{envelope,target_grid_metres}')::bigint =
                envelope_target_grid_metres
            AND (canonical_payload #>> '{envelope,inclusive_lower_bound_metres}')::bigint
                IS NOT DISTINCT FROM envelope_lower_bound_metres
            AND (canonical_payload #>> '{envelope,inclusive_upper_bound_metres}')::bigint
                IS NOT DISTINCT FROM envelope_upper_bound_metres
            AND canonical_payload #>> '{envelope,no_proposal_reason}'
                IS NOT DISTINCT FROM envelope_no_proposal_reason
            AND canonical_payload #>> '{profile_goal}' = profile_goal_state
        )
    ) IS TRUE),
    ADD CONSTRAINT ai_generation_input_current_snapshot_outcome_fk FOREIGN KEY (
        current_distance_snapshot_id,
        session_id,
        user_id,
        current_source_finish_schema_version,
        current_source_finish_sha256,
        current_distance_snapshot_contract_version,
        current_distance_status,
        current_distance_reason
    ) REFERENCES run_distance_analysis_snapshot (
        analysis_snapshot_id,
        source_session_id,
        owner_user_id,
        source_finish_schema_version,
        source_finish_sha256,
        snapshot_contract_version,
        status,
        reason
    ) ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED,
    ADD CONSTRAINT ai_generation_input_current_snapshot_value_fk FOREIGN KEY (
        current_distance_snapshot_id,
        session_id,
        user_id,
        current_source_finish_schema_version,
        current_source_finish_sha256,
        current_distance_snapshot_contract_version,
        current_distance_status,
        current_distance_reason,
        current_distance_metres
    ) REFERENCES run_distance_analysis_snapshot (
        analysis_snapshot_id,
        source_session_id,
        owner_user_id,
        source_finish_schema_version,
        source_finish_sha256,
        snapshot_contract_version,
        status,
        reason,
        canonical_metres
    ) ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED,
    ADD CONSTRAINT ai_generation_input_prior_anchor_start_fk FOREIGN KEY (
        prior_anchor_source_session_id,
        user_id,
        prior_anchor_run_started_at
    ) REFERENCES run_session (
        session_id,
        user_id,
        start_time
    ) ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED,
    ADD CONSTRAINT ai_generation_input_prior_anchor_value_fk FOREIGN KEY (
        prior_anchor_distance_snapshot_id,
        prior_anchor_source_session_id,
        user_id,
        prior_anchor_source_finish_schema_version,
        prior_anchor_source_finish_sha256,
        prior_anchor_distance_snapshot_contract_version,
        prior_anchor_distance_metres
    ) REFERENCES run_distance_analysis_snapshot (
        analysis_snapshot_id,
        source_session_id,
        owner_user_id,
        source_finish_schema_version,
        source_finish_sha256,
        snapshot_contract_version,
        canonical_metres
    ) ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED;
