package com.runningcity.report.coaching.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

@ConfigurationProperties(prefix = "runningcity.coaching.worker")
public class CoachingWorkerProperties {
    private boolean enabled;
    private int maxAttempts = 3;
    private Duration providerTimeout = Duration.ofSeconds(10);
    private Duration leaseDuration = Duration.ofSeconds(30);
    private Duration pollInterval = Duration.ofSeconds(30);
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

    public Duration getProviderTimeout() {
        return providerTimeout;
    }

    public void setProviderTimeout(Duration providerTimeout) {
        this.providerTimeout = providerTimeout;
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
        requirePositive(providerTimeout, "provider-timeout");
        requirePositive(leaseDuration, "lease-duration");
        requirePositive(pollInterval, "poll-interval");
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
    }

    private void requirePositive(Duration value, String name) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalStateException("coaching " + name + " must be positive");
        }
    }
}
