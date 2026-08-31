package com.runningcity.report.job.service;

import com.runningcity.report.job.config.AiRecoveryProperties;
import com.runningcity.report.job.domain.AiJobErrorCode;
import com.runningcity.report.job.domain.AiJobState;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class AiJobRetryPolicyTest {
    private final Instant now = Instant.parse("2026-08-31T00:00:00Z");
    private final AiJobRetryPolicy policy = new AiJobRetryPolicy(properties());

    @Test
    void transientFailuresUseDurableBackoffThenBecomeFinal() {
        AiJobRetryPolicy.Decision first = policy.classify(
                AiJobErrorCode.PROVIDER_5XX, 1, 3, now
        );
        AiJobRetryPolicy.Decision second = policy.classify(
                AiJobErrorCode.PROVIDER_5XX, 2, 3, now
        );
        AiJobRetryPolicy.Decision exhausted = policy.classify(
                AiJobErrorCode.PROVIDER_5XX, 3, 3, now
        );

        assertEquals(AiJobState.FAILED_RETRYABLE, first.state());
        assertEquals(now.plusSeconds(1), first.nextAttemptAt());
        assertEquals(now.plusSeconds(2), second.nextAttemptAt());
        assertEquals(AiJobState.FAILED_FINAL, exhausted.state());
        assertEquals(
                AiJobErrorCode.RETRY_EXHAUSTED_PROVIDER_5XX,
                exhausted.errorCode()
        );
        assertNull(exhausted.nextAttemptAt());
    }

    @Test
    void blankValidationAndPermanentFailuresNeverRetry() {
        for (AiJobErrorCode error : List.of(
                AiJobErrorCode.BLANK_RESPONSE,
                AiJobErrorCode.VALIDATION_SCHEMA,
                AiJobErrorCode.PROVIDER_PERMANENT
        )) {
            AiJobRetryPolicy.Decision decision = policy.classify(error, 1, 3, now);
            assertEquals(AiJobState.FAILED_FINAL, decision.state());
            assertEquals(error, decision.errorCode());
            assertNull(decision.nextAttemptAt());
        }
    }

    private AiRecoveryProperties properties() {
        AiRecoveryProperties properties = new AiRecoveryProperties();
        properties.setMaxAttempts(3);
        properties.setProviderTimeout(Duration.ofMillis(250));
        properties.setLeaseDuration(Duration.ofSeconds(2));
        properties.setBackoff(List.of(Duration.ofSeconds(1), Duration.ofSeconds(2)));
        return properties;
    }
}
