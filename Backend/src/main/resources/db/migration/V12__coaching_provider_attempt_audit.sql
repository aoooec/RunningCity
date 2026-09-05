ALTER TABLE ai_generation_attempt
    ADD COLUMN provider_request_schema_version VARCHAR(20),
    ADD COLUMN provider_prompt_version VARCHAR(80),
    ADD COLUMN provider_request_sha256 CHAR(64),
    ADD CONSTRAINT ai_generation_attempt_provider_audit_chk CHECK (
        (provider_request_schema_version IS NULL
         AND provider_prompt_version IS NULL
         AND provider_request_sha256 IS NULL)
        OR (provider_request_schema_version = '1'
            AND provider_prompt_version = 'RUN_COACHING_PROMPT_V1'
            AND provider_request_sha256 ~ '^[0-9a-f]{64}$')
    );
