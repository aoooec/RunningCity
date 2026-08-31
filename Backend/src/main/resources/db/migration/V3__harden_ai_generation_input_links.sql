ALTER TABLE ai_generation_input
    ADD CONSTRAINT ai_generation_input_identity_uk
        UNIQUE (input_id, user_id, session_id),
    ADD CONSTRAINT ai_generation_input_trace_uk
        UNIQUE (input_id, schema_version, canonical_sha256);

ALTER TABLE ai_generation_job
    DROP CONSTRAINT ai_generation_job_input_id_fkey,
    ALTER COLUMN input_id DROP NOT NULL,
    ADD CONSTRAINT ai_generation_job_input_state_chk CHECK (
        (state = 'WAITING_FOR_INPUTS' AND input_id IS NULL)
        OR (state <> 'WAITING_FOR_INPUTS' AND input_id IS NOT NULL)
    ),
    ADD CONSTRAINT ai_generation_job_input_identity_fk
        FOREIGN KEY (input_id, user_id, session_id)
        REFERENCES ai_generation_input (input_id, user_id, session_id)
        ON DELETE RESTRICT,
    ADD CONSTRAINT ai_generation_job_identity_input_uk
        UNIQUE (job_id, input_id);

ALTER TABLE ai_generation_attempt
    DROP CONSTRAINT ai_generation_attempt_job_id_fkey,
    DROP CONSTRAINT ai_generation_attempt_input_id_fkey,
    ADD CONSTRAINT ai_generation_attempt_job_input_fk
        FOREIGN KEY (job_id, input_id)
        REFERENCES ai_generation_job (job_id, input_id)
        ON DELETE CASCADE,
    ADD CONSTRAINT ai_generation_attempt_input_trace_fk
        FOREIGN KEY (input_id, input_schema_version, input_sha256)
        REFERENCES ai_generation_input (
            input_id, schema_version, canonical_sha256
        )
        ON DELETE RESTRICT;
