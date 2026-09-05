CREATE TABLE run_coaching_mission (
    mission_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    owner_user_id BIGINT NOT NULL REFERENCES users(user_id) ON DELETE RESTRICT,
    activation_result_job_id BIGINT NOT NULL UNIQUE
        REFERENCES run_coaching_generation_result(job_id) ON DELETE RESTRICT,
    source_mission_id BIGINT REFERENCES run_coaching_mission(mission_id) ON DELETE RESTRICT,
    activation_kind VARCHAR(16) NOT NULL
        CHECK (activation_kind IN ('ACCEPT', 'MAINTAIN')),
    criteria_version VARCHAR(50) NOT NULL,
    criteria_sha256 CHAR(64) NOT NULL
        CHECK (criteria_sha256 ~ '^[0-9a-f]{64}$'),
    metric VARCHAR(20) NOT NULL CHECK (metric = 'DISTANCE'),
    operator VARCHAR(20) NOT NULL CHECK (operator = 'GTE'),
    unit VARCHAR(20) NOT NULL CHECK (unit = 'METRES'),
    target_metres BIGINT NOT NULL CHECK (target_metres > 0),
    status VARCHAR(20) NOT NULL
        CHECK (status IN ('ACTIVE', 'COMPLETED', 'REPLACED', 'CANCELLED')),
    activated_at TIMESTAMPTZ(6) NOT NULL DEFAULT clock_timestamp(),
    terminal_at TIMESTAMPTZ(6),
    completed_by_session_id BIGINT REFERENCES run_session(session_id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ(6) NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT coaching_mission_source_not_self_chk
        CHECK (source_mission_id IS NULL OR source_mission_id <> mission_id),
    CONSTRAINT coaching_mission_state_shape_chk CHECK (
        (status = 'ACTIVE' AND terminal_at IS NULL AND completed_by_session_id IS NULL)
        OR (status = 'COMPLETED' AND terminal_at IS NOT NULL
            AND completed_by_session_id IS NOT NULL)
        OR (status IN ('REPLACED', 'CANCELLED') AND terminal_at IS NOT NULL
            AND completed_by_session_id IS NULL)
    ),
    CONSTRAINT coaching_mission_identity_uk UNIQUE (
        mission_id, owner_user_id, criteria_version, criteria_sha256,
        metric, operator, unit, target_metres
    )
);

CREATE UNIQUE INDEX coaching_mission_one_active_owner_uk
    ON run_coaching_mission(owner_user_id)
    WHERE status = 'ACTIVE';

CREATE UNIQUE INDEX coaching_mission_one_completion_session_uk
    ON run_coaching_mission(completed_by_session_id)
    WHERE completed_by_session_id IS NOT NULL;

CREATE INDEX coaching_mission_owner_history_idx
    ON run_coaching_mission(owner_user_id, activated_at DESC, mission_id DESC);

CREATE TABLE run_coaching_input_mission_source (
    input_id BIGINT PRIMARY KEY,
    owner_user_id BIGINT NOT NULL,
    session_id BIGINT NOT NULL,
    source_mission_id BIGINT NOT NULL,
    source_status VARCHAR(20) NOT NULL
        CHECK (source_status IN ('ACTIVE', 'COMPLETED')),
    criteria_version VARCHAR(50) NOT NULL,
    criteria_sha256 CHAR(64) NOT NULL
        CHECK (criteria_sha256 ~ '^[0-9a-f]{64}$'),
    metric VARCHAR(20) NOT NULL CHECK (metric = 'DISTANCE'),
    operator VARCHAR(20) NOT NULL CHECK (operator = 'GTE'),
    unit VARCHAR(20) NOT NULL CHECK (unit = 'METRES'),
    target_metres BIGINT NOT NULL CHECK (target_metres > 0),
    frozen_at TIMESTAMPTZ(6) NOT NULL DEFAULT clock_timestamp(),
    CONSTRAINT coaching_input_mission_source_input_fk FOREIGN KEY (
        input_id, owner_user_id, session_id
    ) REFERENCES ai_generation_input(input_id, user_id, session_id) ON DELETE CASCADE,
    CONSTRAINT coaching_input_mission_source_mission_fk FOREIGN KEY (
        source_mission_id, owner_user_id, criteria_version, criteria_sha256,
        metric, operator, unit, target_metres
    ) REFERENCES run_coaching_mission(
        mission_id, owner_user_id, criteria_version, criteria_sha256,
        metric, operator, unit, target_metres
    ) ON DELETE RESTRICT
);

COMMENT ON TABLE run_coaching_mission IS
    'Coaching-only mission history; intentionally separate from reward missions';
COMMENT ON TABLE run_coaching_input_mission_source IS
    'Forward-only generation-time snapshot; existing inputs are never backfilled';
