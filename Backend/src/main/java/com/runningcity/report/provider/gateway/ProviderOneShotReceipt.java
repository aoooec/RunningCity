package com.runningcity.report.provider.gateway;

import com.runningcity.report.provider.ProviderFailure;
import com.runningcity.report.provider.ProviderFailureCode;
import com.runningcity.report.provider.ProviderValidationDetailCode;

/** Allowlisted one-shot evidence. Provider request/response bodies never enter this value. */
public record ProviderOneShotReceipt(
        Outcome outcome,
        String requestSchemaVersion,
        String promptVersion,
        String responseModel,
        Long inputTokens,
        Long outputTokens,
        Long totalTokens,
        Long latencyMillis,
        int providerCallCount,
        String stableErrorCode,
        String stableValidationDetailCode
) {
    public ProviderOneShotReceipt {
        if (outcome == null || requestSchemaVersion == null
                || requestSchemaVersion.isBlank() || promptVersion == null
                || promptVersion.isBlank() || providerCallCount != 1) {
            throw new IllegalArgumentException("invalid one-shot receipt");
        }
        if ((outcome == Outcome.PASS) == (stableErrorCode != null)) {
            throw new IllegalArgumentException("one-shot receipt outcome mismatch");
        }
        if (stableErrorCode != null && stableErrorCode.isBlank()) {
            throw new IllegalArgumentException("one-shot receipt error code is blank");
        }
        if (stableValidationDetailCode != null) {
            ProviderValidationDetailCode detail = ProviderValidationDetailCode.valueOf(
                    stableValidationDetailCode
            );
            ProviderFailureCode coarse = ProviderFailureCode.valueOf(stableErrorCode);
            if (!detail.isCompatibleWith(coarse)) {
                throw new IllegalArgumentException(
                        "one-shot validation detail does not match coarse code"
                );
            }
        }
    }

    public static ProviderOneShotReceipt success(
            String requestSchemaVersion,
            String promptVersion,
            ProviderResponseMetadata metadata,
            int providerCallCount
    ) {
        return new ProviderOneShotReceipt(
                Outcome.PASS, requestSchemaVersion, promptVersion,
                metadata.model(), metadata.inputTokens(), metadata.outputTokens(),
                metadata.totalTokens(), metadata.latencyMillis(), providerCallCount,
                null, null
        );
    }

    public static ProviderOneShotReceipt failure(
            String requestSchemaVersion,
            String promptVersion,
            int providerCallCount,
            String stableErrorCode
    ) {
        return new ProviderOneShotReceipt(
                Outcome.FAIL, requestSchemaVersion, promptVersion,
                null, null, null, null, null, providerCallCount,
                stableErrorCode, null
        );
    }

    public static ProviderOneShotReceipt failure(
            String requestSchemaVersion,
            String promptVersion,
            int providerCallCount,
            ProviderFailure failure
    ) {
        return new ProviderOneShotReceipt(
                Outcome.FAIL, requestSchemaVersion, promptVersion,
                null, null, null, null, null, providerCallCount,
                failure.code().name(),
                failure.validationDetailCode() == null
                        ? null
                        : failure.validationDetailCode().name()
        );
    }

    public enum Outcome {
        PASS,
        FAIL
    }
}
