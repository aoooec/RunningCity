ALTER TABLE ai_generation_job
    DROP CONSTRAINT ai_generation_job_type_chk,
    ADD CONSTRAINT ai_generation_job_type_chk
        CHECK (job_type IN ('RUN_REPORT_COMPAT', 'RUN_COACHING_V1')),
    ADD CONSTRAINT ai_generation_job_id_input_uk UNIQUE (job_id, input_id);

CREATE TABLE run_coaching_generation_result (
    job_id BIGINT PRIMARY KEY REFERENCES ai_generation_job(job_id) ON DELETE CASCADE,
    input_id BIGINT NOT NULL UNIQUE REFERENCES ai_generation_input(input_id) ON DELETE RESTRICT,
    output_schema_version INTEGER NOT NULL CHECK (output_schema_version = 1),
    result_kind VARCHAR(20) NOT NULL CHECK (result_kind IN ('PROPOSAL', 'REPORT_ONLY')),
    report_text TEXT NOT NULL,
    report_evidence_refs JSONB NOT NULL,
    proposal JSONB,
    report_only_reason VARCHAR(40),
    model VARCHAR(200),
    input_tokens BIGINT,
    output_tokens BIGINT,
    total_tokens BIGINT,
    latency_millis BIGINT NOT NULL,
    created_at TIMESTAMPTZ(6) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT coaching_result_evidence_array_chk
        CHECK (jsonb_typeof(report_evidence_refs) = 'array'),
    CONSTRAINT coaching_result_proposal_shape_chk CHECK (
        (result_kind = 'PROPOSAL' AND proposal IS NOT NULL AND report_only_reason IS NULL)
        OR (result_kind = 'REPORT_ONLY' AND proposal IS NULL AND report_only_reason IS NOT NULL)
    ),
    CONSTRAINT coaching_result_usage_chk CHECK (
        (input_tokens IS NULL OR input_tokens >= 0)
        AND (output_tokens IS NULL OR output_tokens >= 0)
        AND (total_tokens IS NULL OR total_tokens >= 0)
        AND latency_millis >= 0
    )
);

ALTER TABLE run_coaching_generation_result
    ADD CONSTRAINT coaching_result_coaching_job_fk FOREIGN KEY (job_id, input_id)
    REFERENCES ai_generation_job (job_id, input_id) ON DELETE CASCADE;
