package com.runningcity.report.coaching.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

@ConfigurationProperties(prefix = "runningcity.coaching.worker")
public class CoachingWorkerProperties {
    private static final Duration MINIMUM_RESULT_RECORDING_MARGIN = Duration.ofSeconds(5);
    private boolean enabled;
    private int maxAttempts = 3;
    private Duration providerConnectTimeout = Duration.ofSeconds(5);
    private Duration providerReadTimeout = Duration.ofSeconds(90);
    private Duration providerAttemptDeadline = Duration.ofSeconds(100);
    private Duration providerQueueStartWait = Duration.ofSeconds(5);
    private Duration leaseDuration = Duration.ofSeconds(120);
    private Duration pollInterval = Duration.ofSeconds(30);
    private int providerConcurrency = 2;
    private int maxJobsPerDrain = 32;
    private Duration maxDrainDuration = Duration.ofSeconds(5);
    private List<Duration> backoff = new ArrayList<>(List.of(
            Duration.ofSeconds(30),
            Duration.ofMinutes(2)
    ));
    private String workerId = "coaching-worker";

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public void setMaxAttempts(int maxAttempts) {
        this.maxAttempts = maxAttempts;
    }

    public Duration getProviderConnectTimeout() {
        return providerConnectTimeout;
    }

    public void setProviderConnectTimeout(Duration providerConnectTimeout) {
        this.providerConnectTimeout = providerConnectTimeout;
    }

    public Duration getProviderReadTimeout() {
        return providerReadTimeout;
    }

    public void setProviderReadTimeout(Duration providerReadTimeout) {
        this.providerReadTimeout = providerReadTimeout;
    }

    public Duration getProviderAttemptDeadline() {
        return providerAttemptDeadline;
    }

    public void setProviderAttemptDeadline(Duration providerAttemptDeadline) {
        this.providerAttemptDeadline = providerAttemptDeadline;
    }

    public Duration getProviderQueueStartWait() {
        return providerQueueStartWait;
    }

    public void setProviderQueueStartWait(Duration providerQueueStartWait) {
        this.providerQueueStartWait = providerQueueStartWait;
    }

    public Duration getLeaseDuration() {
        return leaseDuration;
    }

    public void setLeaseDuration(Duration leaseDuration) {
        this.leaseDuration = leaseDuration;
    }

    public Duration getPollInterval() {
        return pollInterval;
    }

    public void setPollInterval(Duration pollInterval) {
        this.pollInterval = pollInterval;
    }

    public int getProviderConcurrency() {
        return providerConcurrency;
    }

    public void setProviderConcurrency(int providerConcurrency) {
        this.providerConcurrency = providerConcurrency;
    }

    public int getMaxJobsPerDrain() {
        return maxJobsPerDrain;
    }

    public void setMaxJobsPerDrain(int maxJobsPerDrain) {
        this.maxJobsPerDrain = maxJobsPerDrain;
    }

    public Duration getMaxDrainDuration() {
        return maxDrainDuration;
    }

    public void setMaxDrainDuration(Duration maxDrainDuration) {
        this.maxDrainDuration = maxDrainDuration;
    }

    public List<Duration> getBackoff() {
        return List.copyOf(backoff);
    }

    public void setBackoff(List<Duration> backoff) {
        this.backoff = new ArrayList<>(backoff);
    }

    public String getWorkerId() {
        return workerId;
    }

    public void setWorkerId(String workerId) {
        this.workerId = workerId;
    }

    public void validateJobCreation() {
        if (maxAttempts < 1 || maxAttempts > 10) {
            throw new IllegalStateException("coaching max-attempts must be between 1 and 10");
        }
    }

    public void validateWorker() {
        validateJobCreation();
        requirePositive(providerConnectTimeout, "provider-connect-timeout");
        requirePositive(providerReadTimeout, "provider-read-timeout");
        requirePositive(providerAttemptDeadline, "provider-attempt-deadline");
        requirePositive(providerQueueStartWait, "provider-queue-start-wait");
        requirePositive(leaseDuration, "lease-duration");
        requirePositive(pollInterval, "poll-interval");
        requirePositive(maxDrainDuration, "max-drain-duration");
        if (providerConcurrency < 1 || providerConcurrency > 16) {
            throw new IllegalStateException(
                    "coaching provider-concurrency must be between 1 and 16"
            );
        }
        if (maxJobsPerDrain < 1 || maxJobsPerDrain > 1_000) {
            throw new IllegalStateException(
                    "coaching max-jobs-per-drain must be between 1 and 1000"
            );
        }
        if (workerId == null || workerId.isBlank()) {
            throw new IllegalStateException("coaching worker-id is required");
        }
        if (backoff.size() < maxAttempts - 1
                || backoff.stream().anyMatch(value -> value == null
                || value.isZero() || value.isNegative())) {
            throw new IllegalStateException(
                    "coaching backoff must cover every retryable attempt"
            );
        }
        if (providerConnectTimeout.compareTo(providerReadTimeout) >= 0
                || providerReadTimeout.compareTo(providerAttemptDeadline) >= 0
                || providerQueueStartWait.plus(providerAttemptDeadline)
                .plus(MINIMUM_RESULT_RECORDING_MARGIN)
                .compareTo(leaseDuration) >= 0) {
            throw new IllegalStateException(
                    "coaching timeouts must satisfy connect < read < attempt and "
                            + "queue-start + attempt + 5s result margin < lease"
            );
        }
    }

    private void requirePositive(Duration value, String name) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalStateException("coaching " + name + " must be positive");
        }
    }
}
