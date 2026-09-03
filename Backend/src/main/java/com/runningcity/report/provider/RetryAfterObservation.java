package com.runningcity.report.provider;

import java.util.Objects;

public record RetryAfterObservation(State state, Long delaySeconds) {
    public static final long MAX_DELAY_SECONDS = 3_600L;

    public RetryAfterObservation {
        Objects.requireNonNull(state, "state");
        if (state == State.AVAILABLE_BOUNDED) {
            if (delaySeconds == null || delaySeconds < 0 || delaySeconds > MAX_DELAY_SECONDS) {
                throw new IllegalArgumentException("bounded retry-after requires an in-range delay");
            }
        } else if (delaySeconds != null) {
            throw new IllegalArgumentException("non-bounded retry-after cannot retain a delay");
        }
    }

    public static RetryAfterObservation unavailable() {
        return new RetryAfterObservation(State.UNAVAILABLE, null);
    }

    public static RetryAfterObservation bounded(long delaySeconds) {
        return new RetryAfterObservation(State.AVAILABLE_BOUNDED, delaySeconds);
    }

    public static RetryAfterObservation unusable() {
        return new RetryAfterObservation(State.AVAILABLE_UNUSABLE, null);
    }

    public enum State {
        UNAVAILABLE,
        AVAILABLE_BOUNDED,
        AVAILABLE_UNUSABLE
    }
}
