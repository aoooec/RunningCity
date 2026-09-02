CREATE TABLE distance_snapshot_contract_activation (
    snapshot_contract_version VARCHAR(40) PRIMARY KEY,
    activated_at              timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT distance_snapshot_activation_contract_chk
        CHECK (snapshot_contract_version = 'RCV2-DISTANCE-SNAPSHOT-001')
);

INSERT INTO distance_snapshot_contract_activation (snapshot_contract_version)
VALUES ('RCV2-DISTANCE-SNAPSHOT-001');

CREATE FUNCTION reject_distance_snapshot_activation_change()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'distance snapshot activation records are immutable'
        USING ERRCODE = '55000';
END;
$$;

CREATE TRIGGER trg_reject_distance_snapshot_activation_change
    BEFORE UPDATE OR DELETE ON distance_snapshot_contract_activation
    FOR EACH ROW EXECUTE FUNCTION reject_distance_snapshot_activation_change();

COMMENT ON TABLE distance_snapshot_contract_activation IS
    'Immutable application activation boundary; runtime must not infer this time from Flyway history';
COMMENT ON COLUMN distance_snapshot_contract_activation.activated_at IS
    'Database time from the migration transaction that activates this snapshot contract';
