CREATE TABLE run_distance_analysis_snapshot (
    analysis_snapshot_id         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    source_session_id            BIGINT NOT NULL,
    owner_user_id                BIGINT NOT NULL,
    source_run_type              TEXT NOT NULL,
    source_device_type           TEXT NOT NULL,
    source_finish_schema_version SMALLINT NOT NULL,
    source_finish_sha256         CHAR(64) NOT NULL,
    snapshot_contract_version    VARCHAR(40) NOT NULL,
    source                       VARCHAR(30) NOT NULL,
    unit                         VARCHAR(20) NOT NULL,
    status                       VARCHAR(20) NOT NULL,
    reason                       VARCHAR(30) NOT NULL,
    canonical_metres             BIGINT,
    calculated_at                timestamptz NOT NULL DEFAULT now(),

    CONSTRAINT run_distance_snapshot_session_fk
        FOREIGN KEY (source_session_id)
        REFERENCES run_session(session_id) ON DELETE CASCADE,
    CONSTRAINT run_distance_snapshot_owner_fk
        FOREIGN KEY (owner_user_id)
        REFERENCES users(user_id) ON DELETE RESTRICT,
    CONSTRAINT run_distance_snapshot_run_type_chk
        CHECK (source_run_type = 'NORMAL'),
    CONSTRAINT run_distance_snapshot_device_type_chk
        CHECK (source_device_type = 'PHONE'),
    CONSTRAINT run_distance_snapshot_finish_schema_chk
        CHECK (source_finish_schema_version = 1),
    CONSTRAINT run_distance_snapshot_finish_sha_chk
        CHECK (source_finish_sha256 ~ '^[0-9a-f]{64}$'),
    CONSTRAINT run_distance_snapshot_contract_chk
        CHECK (snapshot_contract_version = 'RCV2-DISTANCE-SNAPSHOT-001'),
    CONSTRAINT run_distance_snapshot_source_chk
        CHECK (source = 'ROUTE_DERIVED'),
    CONSTRAINT run_distance_snapshot_unit_chk
        CHECK (unit = 'METRES'),
    CONSTRAINT run_distance_snapshot_outcome_chk
        CHECK (
            (
                status = 'AVAILABLE'
                AND reason = 'NONE'
                AND canonical_metres IS NOT NULL
                AND canonical_metres >= 0
            )
            OR (
                status = 'MISSING'
                AND reason = 'SOURCE_MISSING'
                AND canonical_metres IS NULL
            )
            OR (
                status = 'INVALID'
                AND reason IN ('NON_FINITE', 'NEGATIVE', 'OUT_OF_RANGE')
                AND canonical_metres IS NULL
            )
        ),
    CONSTRAINT run_distance_snapshot_identity_uk UNIQUE (
        source_session_id,
        source_finish_schema_version,
        source_finish_sha256,
        snapshot_contract_version
    )
);

CREATE INDEX run_distance_snapshot_owner_time_idx
    ON run_distance_analysis_snapshot (
        owner_user_id,
        calculated_at DESC,
        analysis_snapshot_id DESC
    );

CREATE FUNCTION reject_run_distance_snapshot_update()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'run distance analysis snapshots are immutable'
        USING ERRCODE = '55000';
END;
$$;

CREATE TRIGGER trg_reject_run_distance_snapshot_update
    BEFORE UPDATE ON run_distance_analysis_snapshot
    FOR EACH ROW EXECUTE FUNCTION reject_run_distance_snapshot_update();

COMMENT ON TABLE run_distance_analysis_snapshot IS
    'Immutable while retained; source-session deletion follows the existing cascade lifecycle';
COMMENT ON COLUMN run_distance_analysis_snapshot.source_finish_sha256 IS
    'Terminal phone-finish payload fingerprint; never log or expose as a public identifier';
COMMENT ON COLUMN run_distance_analysis_snapshot.snapshot_contract_version IS
    'Binds eligibility selection and RCV2-DISTANCE-FACT-FIXTURE-001 semantics';
