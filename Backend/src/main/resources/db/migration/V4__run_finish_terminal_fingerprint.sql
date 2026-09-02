ALTER TABLE run_session
    ADD COLUMN finish_payload_schema_version SMALLINT,
    ADD COLUMN finish_payload_sha256 CHAR(64);

ALTER TABLE run_session
    ADD CONSTRAINT run_session_finish_fingerprint_pair_chk
        CHECK (
            (finish_payload_schema_version IS NULL)
            = (finish_payload_sha256 IS NULL)
        ),
    ADD CONSTRAINT run_session_finish_schema_version_chk
        CHECK (
            finish_payload_schema_version IS NULL
            OR finish_payload_schema_version = 1
        ),
    ADD CONSTRAINT run_session_finish_sha256_chk
        CHECK (
            finish_payload_sha256 IS NULL
            OR finish_payload_sha256 ~ '^[0-9a-f]{64}$'
        ),
    ADD CONSTRAINT run_session_finish_terminal_chk
        CHECK (
            finish_payload_sha256 IS NULL
            OR end_time IS NOT NULL
        );

COMMENT ON COLUMN run_session.finish_payload_schema_version IS
    'Canonical phone finish payload schema version; NULL on unfinished and legacy finalized rows';
COMMENT ON COLUMN run_session.finish_payload_sha256 IS
    'Lowercase SHA-256 of the canonical phone finish payload; NULL on unfinished and legacy finalized rows';
