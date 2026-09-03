package com.runningcity.report.provider;

public final class ProviderFailureNormalizer {
    private final ProviderFailureClassifier classifier;

    public ProviderFailureNormalizer() {
        this(new ProviderFailureClassifier());
    }

    public ProviderFailureNormalizer(ProviderFailureClassifier classifier) {
        this.classifier = classifier;
    }

    public ProviderFailure normalize(
            ProviderFailureSignal signal,
            Integer httpStatus,
            String retryAfterHeader
    ) {
        return classifier.classify(signal, httpStatus, observeRetryAfter(retryAfterHeader));
    }

    public RetryAfterObservation observeRetryAfter(String header) {
        if (header == null || header.isBlank()) {
            return RetryAfterObservation.unavailable();
        }
        String candidate = header.strip();
        if (!candidate.matches("[0-9]+")) {
            return RetryAfterObservation.unusable();
        }
        try {
            long seconds = Long.parseLong(candidate);
            return seconds <= RetryAfterObservation.MAX_DELAY_SECONDS
                    ? RetryAfterObservation.bounded(seconds)
                    : RetryAfterObservation.unusable();
        } catch (NumberFormatException overflow) {
            return RetryAfterObservation.unusable();
        }
    }
}
