CREATE TABLE run_coaching_result_seen (
    result_job_id BIGINT PRIMARY KEY,
    input_id BIGINT NOT NULL UNIQUE,
    owner_user_id BIGINT NOT NULL,
    session_id BIGINT NOT NULL,
    seen_at TIMESTAMPTZ(6) NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT coaching_result_seen_result_fk FOREIGN KEY (result_job_id, input_id)
        REFERENCES run_coaching_generation_result(job_id, input_id) ON DELETE CASCADE,
    CONSTRAINT coaching_result_seen_input_owner_fk FOREIGN KEY (
        input_id, owner_user_id, session_id
    ) REFERENCES ai_generation_input(input_id, user_id, session_id) ON DELETE RESTRICT
);

CREATE INDEX coaching_result_seen_owner_idx
    ON run_coaching_result_seen(owner_user_id, seen_at DESC, result_job_id DESC);

COMMENT ON TABLE run_coaching_result_seen IS
    'One-way owner-scoped receipt; result reads never insert or update this table';

CREATE FUNCTION reject_run_coaching_result_seen_change()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'coaching result seen receipt is immutable'
        USING ERRCODE = '55000';
END;
$$;

CREATE TRIGGER trg_reject_run_coaching_result_seen_change
    BEFORE UPDATE ON run_coaching_result_seen
    FOR EACH ROW EXECUTE FUNCTION reject_run_coaching_result_seen_change();
