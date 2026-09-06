package com.runningcity.report.provider;

public enum ProviderValidationDetailCode {
    RESPONSE_TOO_LARGE(ProviderFailureCode.VALIDATION_SCHEMA),
    RESPONSE_BOM(ProviderFailureCode.VALIDATION_SCHEMA),
    RESPONSE_UTF8(ProviderFailureCode.VALIDATION_SCHEMA),
    RESPONSE_BLANK(ProviderFailureCode.CONTENT_MISSING),
    RESPONSE_MALFORMED_JSON(ProviderFailureCode.VALIDATION_SCHEMA),
    RESPONSE_DUPLICATE_KEY(ProviderFailureCode.VALIDATION_SCHEMA),
    RESPONSE_TRAILING_TOKEN(ProviderFailureCode.VALIDATION_SCHEMA),
    RESPONSE_SHAPE(ProviderFailureCode.VALIDATION_SCHEMA),
    OUTPUT_BRANCH(ProviderFailureCode.VALIDATION_DOMAIN),
    OUTPUT_TEXT(ProviderFailureCode.VALIDATION_DOMAIN),
    OUTPUT_EVIDENCE(ProviderFailureCode.VALIDATION_DOMAIN),
    PROPOSAL_SHAPE(ProviderFailureCode.VALIDATION_DOMAIN),
    PROPOSAL_CONSTRAINT(ProviderFailureCode.VALIDATION_DOMAIN),
    TARGET_RANGE(ProviderFailureCode.VALIDATION_DOMAIN),
    TARGET_GRID(ProviderFailureCode.VALIDATION_DOMAIN);

    private final ProviderFailureCode coarseCode;

    ProviderValidationDetailCode(ProviderFailureCode coarseCode) {
        this.coarseCode = coarseCode;
    }

    public boolean isCompatibleWith(ProviderFailureCode candidate) {
        return coarseCode == candidate;
    }
}
