ALTER TABLE run_session
    ADD CONSTRAINT run_session_coaching_evaluation_identity_uk UNIQUE (
        session_id, user_id, coaching_mission_at_start_id
    );

CREATE TABLE run_coaching_mission_evaluation (
    evaluation_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    owner_user_id BIGINT NOT NULL,
    session_id BIGINT NOT NULL,
    mission_id BIGINT NOT NULL,
    evaluator_version VARCHAR(50) NOT NULL
        CHECK (evaluator_version = 'RCV2-MISSION-EVALUATOR-001'),
    criteria_version VARCHAR(50) NOT NULL,
    criteria_sha256 CHAR(64) NOT NULL
        CHECK (criteria_sha256 ~ '^[0-9a-f]{64}$'),
    metric VARCHAR(20) NOT NULL CHECK (metric = 'DISTANCE'),
    operator VARCHAR(20) NOT NULL CHECK (operator = 'GTE'),
    unit VARCHAR(20) NOT NULL CHECK (unit = 'METRES'),
    target_metres BIGINT NOT NULL CHECK (target_metres > 0),
    distance_snapshot_id BIGINT NOT NULL,
    source_finish_schema_version SMALLINT NOT NULL CHECK (
        source_finish_schema_version = 1
    ),
    source_finish_sha256 CHAR(64) NOT NULL CHECK (
        source_finish_sha256 ~ '^[0-9a-f]{64}$'
    ),
    distance_snapshot_contract_version VARCHAR(40) NOT NULL CHECK (
        distance_snapshot_contract_version = 'RCV2-DISTANCE-SNAPSHOT-001'
    ),
    distance_status VARCHAR(20) NOT NULL
        CHECK (distance_status IN ('AVAILABLE', 'MISSING', 'INVALID')),
    distance_reason VARCHAR(30) NOT NULL,
    distance_metres BIGINT,
    outcome VARCHAR(20) NOT NULL
        CHECK (outcome IN ('MET', 'NOT_MET', 'UNVERIFIABLE')),
    outcome_reason VARCHAR(30) NOT NULL CHECK (
        outcome_reason IN (
            'TARGET_REACHED', 'BELOW_TARGET',
            'DISTANCE_MISSING', 'DISTANCE_INVALID'
        )
    ),
    completion_applied BOOLEAN NOT NULL,
    evaluated_at TIMESTAMPTZ(6) NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT coaching_evaluation_shape_chk CHECK (
        (
            distance_status = 'AVAILABLE'
            AND distance_reason = 'NONE'
            AND distance_metres IS NOT NULL
            AND distance_metres >= 0
            AND (
                (outcome = 'MET' AND outcome_reason = 'TARGET_REACHED')
                OR (outcome = 'NOT_MET' AND outcome_reason = 'BELOW_TARGET')
            )
        )
        OR (
            distance_status = 'MISSING'
            AND distance_reason = 'SOURCE_MISSING'
            AND distance_metres IS NULL
            AND outcome = 'UNVERIFIABLE'
            AND outcome_reason = 'DISTANCE_MISSING'
        )
        OR (
            distance_status = 'INVALID'
            AND distance_reason IN ('NON_FINITE', 'NEGATIVE', 'OUT_OF_RANGE')
            AND distance_metres IS NULL
            AND outcome = 'UNVERIFIABLE'
            AND outcome_reason = 'DISTANCE_INVALID'
        )
    ),
    CONSTRAINT coaching_evaluation_completion_shape_chk CHECK (
        NOT completion_applied OR outcome = 'MET'
    ),
    CONSTRAINT coaching_evaluation_session_fk FOREIGN KEY (
        session_id, owner_user_id, mission_id
    ) REFERENCES run_session(
        session_id, user_id, coaching_mission_at_start_id
    ) ON DELETE CASCADE,
    CONSTRAINT coaching_evaluation_mission_fk FOREIGN KEY (
        mission_id, owner_user_id, criteria_version, criteria_sha256,
        metric, operator, unit, target_metres
    ) REFERENCES run_coaching_mission(
        mission_id, owner_user_id, criteria_version, criteria_sha256,
        metric, operator, unit, target_metres
    ) ON DELETE RESTRICT,
    CONSTRAINT coaching_evaluation_snapshot_outcome_fk FOREIGN KEY (
        distance_snapshot_id, session_id, owner_user_id,
        source_finish_schema_version, source_finish_sha256,
        distance_snapshot_contract_version, distance_status, distance_reason
    ) REFERENCES run_distance_analysis_snapshot(
        analysis_snapshot_id, source_session_id, owner_user_id,
        source_finish_schema_version, source_finish_sha256,
        snapshot_contract_version, status, reason
    ) ON DELETE RESTRICT,
    CONSTRAINT coaching_evaluation_snapshot_value_fk FOREIGN KEY (
        distance_snapshot_id, session_id, owner_user_id,
        source_finish_schema_version, source_finish_sha256,
        distance_snapshot_contract_version, distance_status, distance_reason,
        distance_metres
    ) REFERENCES run_distance_analysis_snapshot(
        analysis_snapshot_id, source_session_id, owner_user_id,
        source_finish_schema_version, source_finish_sha256,
        snapshot_contract_version, status, reason, canonical_metres
    ) ON DELETE RESTRICT,
    CONSTRAINT coaching_evaluation_session_version_uk UNIQUE (
        session_id, evaluator_version
    ),
    CONSTRAINT coaching_evaluation_identity_uk UNIQUE (
        evaluation_id, owner_user_id, session_id, mission_id,
        evaluator_version, outcome, outcome_reason, completion_applied
    )
);

CREATE UNIQUE INDEX coaching_evaluation_one_completion_mission_uk
    ON run_coaching_mission_evaluation(mission_id)
    WHERE completion_applied;

CREATE INDEX coaching_evaluation_owner_history_idx
    ON run_coaching_mission_evaluation(
        owner_user_id, evaluated_at DESC, evaluation_id DESC
    );

CREATE FUNCTION reject_run_coaching_mission_evaluation_change()
RETURNS trigger
LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'coaching mission evaluation is immutable'
        USING ERRCODE = '55000';
END;
$$;

CREATE TRIGGER trg_reject_run_coaching_mission_evaluation_change
    BEFORE UPDATE ON run_coaching_mission_evaluation
    FOR EACH ROW EXECUTE FUNCTION reject_run_coaching_mission_evaluation_change();
