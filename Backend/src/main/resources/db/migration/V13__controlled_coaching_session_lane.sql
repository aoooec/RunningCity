ALTER TABLE run_session
    ADD COLUMN coaching_generation_lane VARCHAR(24),
    ADD COLUMN coaching_selection_policy_version VARCHAR(50),
    ADD COLUMN coaching_selected_at TIMESTAMPTZ(6),
    ADD CONSTRAINT run_session_coaching_lane_shape_chk CHECK (
        (
            coaching_generation_lane IS NULL
            AND coaching_selection_policy_version IS NULL
            AND coaching_selected_at IS NULL
        )
        OR (
            coaching_generation_lane = 'COACHING_V1'
            AND coaching_selection_policy_version = 'RCV2-COACHING-ADMISSION-001'
            AND coaching_selected_at IS NOT NULL
            AND type = 'NORMAL'
            AND device_type = 'PHONE'
        )
    );

CREATE FUNCTION reject_run_session_coaching_lane_change()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.coaching_generation_lane IS DISTINCT FROM OLD.coaching_generation_lane
       OR NEW.coaching_selection_policy_version IS DISTINCT FROM
          OLD.coaching_selection_policy_version
       OR NEW.coaching_selected_at IS DISTINCT FROM OLD.coaching_selected_at THEN
        RAISE EXCEPTION 'run session coaching lane is immutable'
            USING ERRCODE = '55000';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_reject_run_session_coaching_lane_change
    BEFORE UPDATE OF coaching_generation_lane,
                     coaching_selection_policy_version,
                     coaching_selected_at
    ON run_session
    FOR EACH ROW EXECUTE FUNCTION reject_run_session_coaching_lane_change();

CREATE INDEX run_session_coaching_lane_idx
    ON run_session (session_id)
    WHERE coaching_generation_lane = 'COACHING_V1';

COMMENT ON COLUMN run_session.coaching_generation_lane IS
    'Immutable per-session generation lane; NULL means LEGACY';
COMMENT ON COLUMN run_session.coaching_selection_policy_version IS
    'Server admission policy captured with a COACHING_V1 selection';
COMMENT ON COLUMN run_session.coaching_selected_at IS
    'Database time captured in the original selected session insert';
