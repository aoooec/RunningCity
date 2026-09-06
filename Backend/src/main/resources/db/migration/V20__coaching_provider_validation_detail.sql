ALTER TABLE ai_generation_attempt
    ADD COLUMN provider_validation_detail_code VARCHAR(40),
    ADD CONSTRAINT ai_generation_attempt_validation_detail_chk CHECK (
        provider_validation_detail_code IS NULL
        OR (
            provider_call_count = 1
            AND outcome = 'FAILED_FINAL'
            AND (
                (
                    error_code = 'VALIDATION_DOMAIN'
                    AND provider_validation_detail_code IN (
                        'OUTPUT_BRANCH',
                        'OUTPUT_TEXT',
                        'OUTPUT_EVIDENCE',
                        'PROPOSAL_SHAPE',
                        'PROPOSAL_CONSTRAINT',
                        'TARGET_RANGE',
                        'TARGET_GRID'
                    )
                )
                OR (
                    error_code = 'VALIDATION_SCHEMA'
                    AND provider_validation_detail_code IN (
                        'RESPONSE_TOO_LARGE',
                        'RESPONSE_BOM',
                        'RESPONSE_UTF8',
                        'RESPONSE_MALFORMED_JSON',
                        'RESPONSE_DUPLICATE_KEY',
                        'RESPONSE_TRAILING_TOKEN',
                        'RESPONSE_SHAPE'
                    )
                )
                OR (
                    error_code = 'BLANK_RESPONSE'
                    AND provider_validation_detail_code = 'RESPONSE_BLANK'
                )
            )
        )
    );
