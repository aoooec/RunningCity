ALTER TABLE run_session
    ADD COLUMN coaching_mission_at_start_id BIGINT,
    ADD COLUMN coaching_binding_contract_version VARCHAR(50),
    ADD COLUMN coaching_cancelled_at TIMESTAMPTZ(6),
    ADD CONSTRAINT run_session_coaching_mission_owner_fk FOREIGN KEY (
        coaching_mission_at_start_id, user_id
    ) REFERENCES run_coaching_mission(mission_id, owner_user_id)
      ON DELETE RESTRICT,
    ADD CONSTRAINT run_session_coaching_binding_shape_chk CHECK (
        (
            coaching_generation_lane IS NULL
            AND coaching_mission_at_start_id IS NULL
            AND coaching_binding_contract_version IS NULL
            AND coaching_cancelled_at IS NULL
        )
        OR (
            coaching_generation_lane = 'COACHING_V1'
            AND coaching_binding_contract_version IS NULL
        )
        OR (
            coaching_generation_lane = 'COACHING_V1'
            AND coaching_binding_contract_version =
                'RCV2-COACHING-SESSION-BINDING-001'
        )
    ),
    ADD CONSTRAINT run_session_coaching_cancel_shape_chk CHECK (
        coaching_cancelled_at IS NULL
        OR (
            coaching_generation_lane = 'COACHING_V1'
            AND end_time IS NULL
            AND finish_payload_schema_version IS NULL
            AND finish_payload_sha256 IS NULL
            AND reflection_wait_started_at IS NULL
            AND reflection_deadline_at IS NULL
            AND reflection_terminal_reason IS NULL
            AND reflection_terminal_at IS NULL
        )
    );

CREATE UNIQUE INDEX run_session_one_open_coaching_owner_uk
    ON run_session(user_id)
    WHERE coaching_generation_lane = 'COACHING_V1'
      AND end_time IS NULL
      AND coaching_cancelled_at IS NULL;

CREATE FUNCTION guard_run_session_coaching_binding()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.coaching_mission_at_start_id IS DISTINCT FROM
       OLD.coaching_mission_at_start_id THEN
        RAISE EXCEPTION 'coaching mission-at-start binding is immutable'
            USING ERRCODE = '55000';
    END IF;
    IF NEW.coaching_binding_contract_version IS DISTINCT FROM
       OLD.coaching_binding_contract_version THEN
        RAISE EXCEPTION 'coaching session binding contract is immutable'
            USING ERRCODE = '55000';
    END IF;
    IF OLD.coaching_cancelled_at IS NOT NULL
       AND NEW.coaching_cancelled_at IS DISTINCT FROM
           OLD.coaching_cancelled_at THEN
        RAISE EXCEPTION 'coaching session cancellation is terminal'
            USING ERRCODE = '55000';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_guard_run_session_coaching_binding
    BEFORE UPDATE OF coaching_mission_at_start_id,
                     coaching_binding_contract_version,
                     coaching_cancelled_at
    ON run_session
    FOR EACH ROW EXECUTE FUNCTION guard_run_session_coaching_binding();

COMMENT ON COLUMN run_session.coaching_mission_at_start_id IS
    'Nullable immutable ACTIVE coaching mission observed in the selected create transaction';
COMMENT ON COLUMN run_session.coaching_cancelled_at IS
    'Explicit terminal cancellation time for an unfinished selected coaching session';
COMMENT ON COLUMN run_session.coaching_binding_contract_version IS
    'Forward-only server-side active-session and mission-at-start binding contract';
