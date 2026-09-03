ALTER TABLE run_session
    ADD COLUMN reflection_wait_started_at timestamptz,
    ADD COLUMN reflection_deadline_at timestamptz,
    ADD COLUMN reflection_terminal_reason text,
    ADD COLUMN reflection_terminal_at timestamptz;

ALTER TABLE run_session
    ADD CONSTRAINT run_session_reflection_lifecycle_chk
        CHECK (
            (
                reflection_wait_started_at IS NULL
                AND reflection_deadline_at IS NULL
                AND reflection_terminal_reason IS NULL
                AND reflection_terminal_at IS NULL
            )
            OR (
                reflection_wait_started_at IS NOT NULL
                AND reflection_deadline_at =
                    reflection_wait_started_at + INTERVAL '30 minutes'
                AND end_time IS NOT NULL
                AND type = 'NORMAL'
                AND device_type = 'PHONE'
                AND finish_payload_schema_version = 1
                AND finish_payload_sha256 IS NOT NULL
                AND (
                    (
                        reflection_terminal_reason IS NULL
                        AND reflection_terminal_at IS NULL
                    )
                    OR (
                        reflection_terminal_reason IN ('SUBMITTED', 'SKIPPED_BY_USER')
                        AND reflection_terminal_at IS NOT NULL
                        AND reflection_terminal_at < reflection_deadline_at
                    )
                    OR (
                        reflection_terminal_reason = 'TIMED_OUT'
                        AND reflection_terminal_at IS NOT NULL
                        AND reflection_terminal_at >= reflection_deadline_at
                    )
                )
            )
        );

CREATE INDEX run_session_reflection_pending_deadline_idx
    ON run_session (reflection_deadline_at, session_id)
    WHERE reflection_wait_started_at IS NOT NULL
      AND reflection_terminal_reason IS NULL;

CREATE TABLE run_reflection_version (
    session_id        BIGINT NOT NULL,
    version_no        INTEGER NOT NULL,
    command_id        UUID NOT NULL,
    perceived_effort  SMALLINT NOT NULL,
    satisfaction      SMALLINT NOT NULL,
    note              VARCHAR(500),
    updated_at        timestamptz NOT NULL DEFAULT clock_timestamp(),

    CONSTRAINT run_reflection_version_pk
        PRIMARY KEY (session_id, version_no),
    CONSTRAINT run_reflection_version_session_fk
        FOREIGN KEY (session_id)
        REFERENCES run_session(session_id) ON DELETE CASCADE,
    CONSTRAINT run_reflection_version_command_uk
        UNIQUE (session_id, command_id),
    CONSTRAINT run_reflection_version_number_chk
        CHECK (version_no > 0),
    CONSTRAINT run_reflection_version_effort_chk
        CHECK (perceived_effort BETWEEN 1 AND 5),
    CONSTRAINT run_reflection_version_satisfaction_chk
        CHECK (satisfaction BETWEEN 1 AND 3),
    CONSTRAINT run_reflection_version_note_length_chk
        CHECK (note IS NULL OR char_length(note) <= 500)
);

CREATE FUNCTION guard_run_session_reflection_lifecycle()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    IF OLD.reflection_wait_started_at IS NOT NULL
       AND (
           NEW.reflection_wait_started_at IS DISTINCT FROM OLD.reflection_wait_started_at
           OR NEW.reflection_deadline_at IS DISTINCT FROM OLD.reflection_deadline_at
       ) THEN
        RAISE EXCEPTION 'run reflection wait window is immutable once started'
            USING ERRCODE = '55000';
    END IF;

    IF OLD.reflection_terminal_reason IS NOT NULL
       AND (
           NEW.reflection_terminal_reason IS DISTINCT FROM OLD.reflection_terminal_reason
           OR NEW.reflection_terminal_at IS DISTINCT FROM OLD.reflection_terminal_at
       ) THEN
        RAISE EXCEPTION 'run reflection terminal decision is immutable'
            USING ERRCODE = '55000';
    END IF;

    RETURN NEW;
END;
$$;

CREATE TRIGGER trg_guard_run_session_reflection_lifecycle
    BEFORE UPDATE ON run_session
    FOR EACH ROW EXECUTE FUNCTION guard_run_session_reflection_lifecycle();

CREATE FUNCTION reject_run_reflection_version_update()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'run reflection versions are immutable'
        USING ERRCODE = '55000';
END;
$$;

CREATE TRIGGER trg_reject_run_reflection_version_update
    BEFORE UPDATE ON run_reflection_version
    FOR EACH ROW EXECUTE FUNCTION reject_run_reflection_version_update();

COMMENT ON COLUMN run_session.reflection_wait_started_at IS
    'Persisted server finish-acceptance timestamp copied during isolated bootstrap';
COMMENT ON COLUMN run_session.reflection_deadline_at IS
    'Exactly 30 minutes after reflection_wait_started_at';
COMMENT ON COLUMN run_session.reflection_terminal_reason IS
    'Immutable current-cycle decision: SUBMITTED, SKIPPED_BY_USER, or TIMED_OUT';
COMMENT ON TABLE run_reflection_version IS
    'Append-only user reflection versions; late versions do not reopen a terminal cycle';

