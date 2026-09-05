package com.runningcity.report.job.service;

import com.runningcity.report.job.config.AiRecoveryProperties;
import com.runningcity.report.job.domain.AiJobErrorCode;
import com.runningcity.report.job.domain.AiJobState;

import java.time.Instant;
import java.time.Duration;
import java.util.List;

public final class AiJobRetryPolicy {
    private final List<Duration> backoff;

    public AiJobRetryPolicy(AiRecoveryProperties properties) {
        this(properties.getBackoff());
    }

    public AiJobRetryPolicy(List<Duration> backoff) {
        this.backoff = List.copyOf(backoff);
    }

    public Decision classify(
            AiJobErrorCode cause,
            int attemptNo,
            int maxAttempts,
            Instant now
    ) {
        if (!cause.isTransientFailure()) {
            return new Decision(AiJobState.FAILED_FINAL, cause, null);
        }
        if (attemptNo >= maxAttempts) {
            return new Decision(
                    AiJobState.FAILED_FINAL,
                    exhausted(cause),
                    null
            );
        }
        if (attemptNo < 1 || attemptNo > backoff.size()) {
            throw new IllegalArgumentException("attempt has no approved backoff");
        }
        return new Decision(
                AiJobState.FAILED_RETRYABLE,
                cause,
                now.plus(backoff.get(attemptNo - 1))
        );
    }

    private AiJobErrorCode exhausted(AiJobErrorCode cause) {
        return switch (cause) {
            case PROVIDER_TIMEOUT -> AiJobErrorCode.RETRY_EXHAUSTED_TIMEOUT;
            case PROVIDER_RATE_LIMIT -> AiJobErrorCode.RETRY_EXHAUSTED_RATE_LIMIT;
            case PROVIDER_5XX -> AiJobErrorCode.RETRY_EXHAUSTED_PROVIDER_5XX;
            case INFRASTRUCTURE_TEMPORARY ->
                    AiJobErrorCode.RETRY_EXHAUSTED_INFRASTRUCTURE;
            default -> throw new IllegalArgumentException("cause is not transient");
        };
    }

    public record Decision(
            AiJobState state,
            AiJobErrorCode errorCode,
            Instant nextAttemptAt
    ) {
    }
}
