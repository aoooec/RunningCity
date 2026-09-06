ALTER TABLE ai_generation_attempt
    DROP CONSTRAINT ai_generation_attempt_provider_audit_chk,
    ADD CONSTRAINT ai_generation_attempt_provider_audit_chk CHECK (
        (
            provider_request_schema_version IS NULL
            AND provider_prompt_version IS NULL
            AND provider_request_sha256 IS NULL
        ) OR (
            provider_request_schema_version='1'
            AND provider_prompt_version='RUN_COACHING_PROMPT_V1'
            AND provider_request_sha256 ~ '^[0-9a-f]{64}$'
        ) OR (
            provider_request_schema_version='2'
            AND provider_prompt_version='RUN_COACHING_PROMPT_V2'
            AND provider_request_sha256 ~ '^[0-9a-f]{64}$'
        ) OR (
            provider_request_schema_version='2'
            AND provider_prompt_version='RUN_COACHING_PROMPT_V3'
            AND provider_request_sha256 ~ '^[0-9a-f]{64}$'
        ) OR (
            provider_request_schema_version='2'
            AND provider_prompt_version='RUN_COACHING_PROMPT_V4'
            AND provider_request_sha256 ~ '^[0-9a-f]{64}$'
        ) OR (
            provider_request_schema_version='2'
            AND provider_prompt_version='RUN_COACHING_PROMPT_V5'
            AND provider_request_sha256 ~ '^[0-9a-f]{64}$'
        )
    );
