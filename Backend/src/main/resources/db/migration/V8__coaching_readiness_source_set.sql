CREATE TABLE coaching_readiness_contract_activation (
    readiness_contract_version VARCHAR(50) PRIMARY KEY,
    activated_at               timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT coaching_readiness_activation_contract_chk
        CHECK (readiness_contract_version = 'RCV2-COACHING-READINESS-001')
);

INSERT INTO coaching_readiness_contract_activation (readiness_contract_version)
VALUES ('RCV2-COACHING-READINESS-001');

CREATE FUNCTION reject_coaching_readiness_activation_change()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'coaching readiness activation records are immutable'
        USING ERRCODE = '55000';
END;
$$;

CREATE TRIGGER trg_reject_coaching_readiness_activation_change
    BEFORE UPDATE OR DELETE ON coaching_readiness_contract_activation
    FOR EACH ROW EXECUTE FUNCTION reject_coaching_readiness_activation_change();

ALTER TABLE run_session
    ADD CONSTRAINT run_session_coaching_source_identity_uk UNIQUE (
        session_id,
        user_id,
        finish_payload_schema_version,
        finish_payload_sha256,
        reflection_terminal_reason,
        reflection_terminal_at
    );

ALTER TABLE run_distance_analysis_snapshot
    ADD CONSTRAINT run_distance_snapshot_coaching_identity_uk UNIQUE (
        analysis_snapshot_id,
        source_session_id,
        owner_user_id,
        source_finish_schema_version,
        source_finish_sha256,
        snapshot_contract_version
    );

ALTER TABLE run_reflection_version
    ADD CONSTRAINT run_reflection_version_coaching_identity_uk UNIQUE (
        session_id,
        version_no,
        updated_at
    );

CREATE TABLE coaching_generation_source_set (
    source_set_id                      BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    owner_user_id                     BIGINT NOT NULL,
    session_id                        BIGINT NOT NULL,
    source_finish_schema_version      SMALLINT NOT NULL,
    source_finish_sha256              CHAR(64) NOT NULL,
    distance_snapshot_id              BIGINT NOT NULL,
    distance_snapshot_contract_version VARCHAR(40) NOT NULL,
    reflection_terminal_reason        TEXT NOT NULL,
    reflection_terminal_at            timestamptz NOT NULL,
    terminal_reflection_version_no    INTEGER,
    terminal_reflection_updated_at    timestamptz,
    readiness_contract_version        VARCHAR(50) NOT NULL,
    ready_at                          timestamptz NOT NULL DEFAULT clock_timestamp(),

    CONSTRAINT coaching_source_set_contract_chk CHECK (
        readiness_contract_version = 'RCV2-COACHING-READINESS-001'
    ),
    CONSTRAINT coaching_source_set_finish_schema_chk
        CHECK (source_finish_schema_version = 1),
    CONSTRAINT coaching_source_set_finish_sha_chk
        CHECK (source_finish_sha256 ~ '^[0-9a-f]{64}$'),
    CONSTRAINT coaching_source_set_distance_contract_chk CHECK (
        distance_snapshot_contract_version = 'RCV2-DISTANCE-SNAPSHOT-001'
    ),
    CONSTRAINT coaching_source_set_reflection_terminal_chk CHECK (
        (
            reflection_terminal_reason = 'SUBMITTED'
            AND terminal_reflection_version_no = 1
            AND terminal_reflection_updated_at IS NOT NULL
            AND terminal_reflection_updated_at = reflection_terminal_at
        )
        OR (
            reflection_terminal_reason IN ('SKIPPED_BY_USER', 'TIMED_OUT')
            AND terminal_reflection_version_no IS NULL
            AND terminal_reflection_updated_at IS NULL
        )
    ),
    CONSTRAINT coaching_source_set_session_contract_uk UNIQUE (
        session_id,
        readiness_contract_version
    ),
    CONSTRAINT coaching_source_set_activation_fk
        FOREIGN KEY (readiness_contract_version)
        REFERENCES coaching_readiness_contract_activation(readiness_contract_version)
        ON DELETE RESTRICT,
    CONSTRAINT coaching_source_set_session_identity_fk
        FOREIGN KEY (
            session_id,
            owner_user_id,
            source_finish_schema_version,
            source_finish_sha256,
            reflection_terminal_reason,
            reflection_terminal_at
        ) REFERENCES run_session (
            session_id,
            user_id,
            finish_payload_schema_version,
            finish_payload_sha256,
            reflection_terminal_reason,
            reflection_terminal_at
        ) ON DELETE CASCADE,
    CONSTRAINT coaching_source_set_distance_identity_fk
        FOREIGN KEY (
            distance_snapshot_id,
            session_id,
            owner_user_id,
            source_finish_schema_version,
            source_finish_sha256,
            distance_snapshot_contract_version
        ) REFERENCES run_distance_analysis_snapshot (
            analysis_snapshot_id,
            source_session_id,
            owner_user_id,
            source_finish_schema_version,
            source_finish_sha256,
            snapshot_contract_version
        ) ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED,
    CONSTRAINT coaching_source_set_reflection_identity_fk
        FOREIGN KEY (
            session_id,
            terminal_reflection_version_no,
            terminal_reflection_updated_at
        ) REFERENCES run_reflection_version (
            session_id,
            version_no,
            updated_at
        ) ON DELETE NO ACTION DEFERRABLE INITIALLY DEFERRED
);

CREATE INDEX coaching_source_set_owner_ready_idx
    ON coaching_generation_source_set (
        owner_user_id,
        ready_at,
        source_set_id
    );

CREATE FUNCTION reject_coaching_generation_source_set_update()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'coaching generation source sets are immutable'
        USING ERRCODE = '55000';
END;
$$;

CREATE TRIGGER trg_reject_coaching_generation_source_set_update
    BEFORE UPDATE ON coaching_generation_source_set
    FOR EACH ROW EXECUTE FUNCTION reject_coaching_generation_source_set_update();

COMMENT ON TABLE coaching_readiness_contract_activation IS
    'Immutable data-readiness activation boundary; it does not enable AI execution';
COMMENT ON TABLE coaching_generation_source_set IS
    'Immutable exact terminal sources for one future coaching input; no job is created here';
COMMENT ON COLUMN coaching_generation_source_set.source_finish_sha256 IS
    'Terminal phone-finish fingerprint; never log or expose as a public identifier';
COMMENT ON COLUMN coaching_generation_source_set.ready_at IS
    'Database ordering time; use source_set_id as the stable owner-scoped tie-breaker';
