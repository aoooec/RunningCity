package com.runningcity.report.job.domain;

import org.junit.jupiter.api.Test;

import java.util.EnumSet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiJobStateContractTest {
    @Test
    void stateCatalogMatchesAcceptedSixStateContract() {
        assertEquals(
                EnumSet.allOf(AiJobState.class),
                EnumSet.of(
                        AiJobState.WAITING_FOR_INPUTS,
                        AiJobState.PENDING,
                        AiJobState.PROCESSING,
                        AiJobState.SUCCEEDED,
                        AiJobState.FAILED_RETRYABLE,
                        AiJobState.FAILED_FINAL
                )
        );
    }

    @Test
    void onlyTransientProviderAndInfrastructureErrorsAreRetryable() {
        assertTrue(AiJobErrorCode.PROVIDER_TIMEOUT.isTransientFailure());
        assertTrue(AiJobErrorCode.PROVIDER_RATE_LIMIT.isTransientFailure());
        assertTrue(AiJobErrorCode.PROVIDER_5XX.isTransientFailure());
        assertTrue(AiJobErrorCode.INFRASTRUCTURE_TEMPORARY.isTransientFailure());
        assertFalse(AiJobErrorCode.BLANK_RESPONSE.isTransientFailure());
        assertFalse(AiJobErrorCode.VALIDATION_SCHEMA.isTransientFailure());
        assertFalse(AiJobErrorCode.PROVIDER_PERMANENT.isTransientFailure());
    }
}
