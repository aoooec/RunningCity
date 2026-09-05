ALTER TABLE run_coaching_generation_result
    ADD CONSTRAINT coaching_result_job_input_uk UNIQUE (job_id, input_id);

ALTER TABLE run_session
    ADD CONSTRAINT run_session_coaching_owner_uk UNIQUE (session_id, user_id);

ALTER TABLE ai_generation_job
    ADD CONSTRAINT ai_generation_job_coaching_owner_uk UNIQUE (
        job_id, user_id, session_id
    );

ALTER TABLE run_coaching_mission
    ADD COLUMN activation_session_id BIGINT,
    ADD COLUMN activation_origin VARCHAR(32) NOT NULL DEFAULT 'PROPOSAL_DECISION'
        CHECK (activation_origin IN (
            'PROPOSAL_DECISION', 'REPORT_ONLY_MAINTAIN'
        ));

UPDATE run_coaching_mission mission
SET activation_session_id = job.session_id
FROM ai_generation_job job
WHERE job.job_id = mission.activation_result_job_id;

ALTER TABLE run_coaching_mission
    ALTER COLUMN activation_session_id SET NOT NULL,
    ALTER COLUMN activation_result_job_id DROP NOT NULL,
    ADD CONSTRAINT coaching_mission_activation_session_fk
        FOREIGN KEY (activation_session_id) REFERENCES run_session(session_id)
        ON DELETE RESTRICT,
    ADD CONSTRAINT coaching_mission_identity_owner_uk UNIQUE (
        mission_id, owner_user_id
    ),
    ADD CONSTRAINT coaching_mission_activation_owner_fk FOREIGN KEY (
        activation_session_id, owner_user_id
    ) REFERENCES run_session(session_id, user_id) ON DELETE RESTRICT,
    ADD CONSTRAINT coaching_mission_activation_result_owner_fk FOREIGN KEY (
        activation_result_job_id, owner_user_id, activation_session_id
    ) REFERENCES ai_generation_job(job_id, user_id, session_id) ON DELETE RESTRICT,
    ADD CONSTRAINT coaching_mission_source_owner_fk FOREIGN KEY (
        source_mission_id, owner_user_id
    ) REFERENCES run_coaching_mission(mission_id, owner_user_id) ON DELETE RESTRICT,
    ADD CONSTRAINT coaching_mission_completion_owner_fk FOREIGN KEY (
        completed_by_session_id, owner_user_id
    ) REFERENCES run_session(session_id, user_id) ON DELETE RESTRICT,
    ADD CONSTRAINT coaching_mission_activation_source_chk CHECK (
        (activation_origin = 'PROPOSAL_DECISION'
            AND activation_result_job_id IS NOT NULL)
        OR (activation_origin = 'REPORT_ONLY_MAINTAIN'
            AND activation_result_job_id IS NULL
            AND activation_kind = 'MAINTAIN'
            AND source_mission_id IS NOT NULL)
    );

CREATE UNIQUE INDEX coaching_mission_activation_origin_uk
    ON run_coaching_mission(activation_session_id, activation_origin);

CREATE FUNCTION reject_coaching_input_mission_source_change()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'coaching input mission source is immutable'
        USING ERRCODE = '55000';
END;
$$;

CREATE TRIGGER trg_reject_coaching_input_mission_source_change
    BEFORE UPDATE ON run_coaching_input_mission_source
    FOR EACH ROW EXECUTE FUNCTION reject_coaching_input_mission_source_change();

CREATE TABLE run_coaching_proposal_decision (
    result_job_id BIGINT PRIMARY KEY,
    input_id BIGINT NOT NULL UNIQUE,
    owner_user_id BIGINT NOT NULL,
    session_id BIGINT NOT NULL,
    decision_type VARCHAR(16) NOT NULL
        CHECK (decision_type IN ('ACCEPT', 'MAINTAIN', 'REJECT')),
    expected_active_mission_id BIGINT
        REFERENCES run_coaching_mission(mission_id) ON DELETE RESTRICT,
    resulting_mission_id BIGINT
        REFERENCES run_coaching_mission(mission_id) ON DELETE RESTRICT,
    profile_sync VARCHAR(16) NOT NULL DEFAULT 'NONE'
        CHECK (profile_sync = 'NONE'),
    decided_at TIMESTAMPTZ(6) NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT coaching_decision_result_fk FOREIGN KEY (result_job_id, input_id)
        REFERENCES run_coaching_generation_result(job_id, input_id) ON DELETE CASCADE,
    CONSTRAINT coaching_decision_input_owner_fk FOREIGN KEY (
        input_id, owner_user_id, session_id
    ) REFERENCES ai_generation_input(input_id, user_id, session_id) ON DELETE RESTRICT,
    CONSTRAINT coaching_decision_expected_owner_fk FOREIGN KEY (
        expected_active_mission_id, owner_user_id
    ) REFERENCES run_coaching_mission(mission_id, owner_user_id) ON DELETE RESTRICT,
    CONSTRAINT coaching_decision_resulting_owner_fk FOREIGN KEY (
        resulting_mission_id, owner_user_id
    ) REFERENCES run_coaching_mission(mission_id, owner_user_id) ON DELETE RESTRICT,
    CONSTRAINT coaching_decision_shape_chk CHECK (
        (decision_type = 'REJECT' AND resulting_mission_id IS NULL
            AND expected_active_mission_id IS NULL)
        OR (decision_type = 'MAINTAIN' AND resulting_mission_id IS NOT NULL
            AND expected_active_mission_id IS NULL)
        OR (decision_type = 'ACCEPT' AND resulting_mission_id IS NOT NULL)
    )
);

CREATE FUNCTION reject_run_coaching_decision_change()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'coaching proposal decision is immutable'
        USING ERRCODE = '55000';
END;
$$;

CREATE TRIGGER trg_reject_run_coaching_decision_change
    BEFORE UPDATE ON run_coaching_proposal_decision
    FOR EACH ROW EXECUTE FUNCTION reject_run_coaching_decision_change();

CREATE TABLE run_coaching_report_only_maintain_action (
    result_job_id BIGINT PRIMARY KEY,
    input_id BIGINT NOT NULL UNIQUE,
    owner_user_id BIGINT NOT NULL,
    session_id BIGINT NOT NULL,
    source_mission_id BIGINT NOT NULL
        REFERENCES run_coaching_mission(mission_id) ON DELETE RESTRICT,
    resulting_mission_id BIGINT NOT NULL
        REFERENCES run_coaching_mission(mission_id) ON DELETE RESTRICT,
    maintained_at TIMESTAMPTZ(6) NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT coaching_report_maintain_result_fk FOREIGN KEY (result_job_id, input_id)
        REFERENCES run_coaching_generation_result(job_id, input_id) ON DELETE CASCADE,
    CONSTRAINT coaching_report_maintain_input_owner_fk FOREIGN KEY (
        input_id, owner_user_id, session_id
    ) REFERENCES ai_generation_input(input_id, user_id, session_id) ON DELETE RESTRICT,
    CONSTRAINT coaching_report_maintain_source_owner_fk FOREIGN KEY (
        source_mission_id, owner_user_id
    ) REFERENCES run_coaching_mission(mission_id, owner_user_id) ON DELETE RESTRICT,
    CONSTRAINT coaching_report_maintain_resulting_owner_fk FOREIGN KEY (
        resulting_mission_id, owner_user_id
    ) REFERENCES run_coaching_mission(mission_id, owner_user_id) ON DELETE RESTRICT
);

CREATE TRIGGER trg_reject_run_coaching_report_maintain_change
    BEFORE UPDATE ON run_coaching_report_only_maintain_action
    FOR EACH ROW EXECUTE FUNCTION reject_run_coaching_decision_change();

CREATE FUNCTION guard_run_coaching_mission_change()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.owner_user_id IS DISTINCT FROM OLD.owner_user_id
       OR NEW.activation_result_job_id IS DISTINCT FROM OLD.activation_result_job_id
       OR NEW.activation_session_id IS DISTINCT FROM OLD.activation_session_id
       OR NEW.activation_origin IS DISTINCT FROM OLD.activation_origin
       OR NEW.source_mission_id IS DISTINCT FROM OLD.source_mission_id
       OR NEW.activation_kind IS DISTINCT FROM OLD.activation_kind
       OR NEW.criteria_version IS DISTINCT FROM OLD.criteria_version
       OR NEW.criteria_sha256 IS DISTINCT FROM OLD.criteria_sha256
       OR NEW.metric IS DISTINCT FROM OLD.metric
       OR NEW.operator IS DISTINCT FROM OLD.operator
       OR NEW.unit IS DISTINCT FROM OLD.unit
       OR NEW.target_metres IS DISTINCT FROM OLD.target_metres
       OR NEW.activated_at IS DISTINCT FROM OLD.activated_at
       OR NEW.created_at IS DISTINCT FROM OLD.created_at THEN
        RAISE EXCEPTION 'coaching mission identity and criteria are immutable'
            USING ERRCODE = '55000';
    END IF;
    IF OLD.status <> 'ACTIVE'
       AND (NEW.status IS DISTINCT FROM OLD.status
            OR NEW.terminal_at IS DISTINCT FROM OLD.terminal_at
            OR NEW.completed_by_session_id IS DISTINCT FROM OLD.completed_by_session_id) THEN
        RAISE EXCEPTION 'terminal coaching mission is immutable'
            USING ERRCODE = '55000';
    END IF;
    IF OLD.status = 'ACTIVE' AND NEW.status NOT IN (
        'ACTIVE', 'COMPLETED', 'REPLACED', 'CANCELLED'
    ) THEN
        RAISE EXCEPTION 'invalid coaching mission transition'
            USING ERRCODE = '55000';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_guard_run_coaching_mission_change
    BEFORE UPDATE ON run_coaching_mission
    FOR EACH ROW EXECUTE FUNCTION guard_run_coaching_mission_change();
