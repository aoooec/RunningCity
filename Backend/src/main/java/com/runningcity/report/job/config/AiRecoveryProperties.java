package com.runningcity.report.job.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

@ConfigurationProperties(prefix = "runningcity.ai.recovery")
public class AiRecoveryProperties {
    private AiRecoveryMode mode = AiRecoveryMode.LEGACY;
    private Integer maxAttempts;
    private Duration providerTimeout;
    private Duration leaseDuration;
    private Duration pollInterval;
    private List<Duration> backoff = new ArrayList<>();
    private String workerId;

    public AiRecoveryMode getMode() {
        return mode;
    }

    public void setMode(AiRecoveryMode mode) {
        this.mode = mode;
    }

    public Integer getMaxAttempts() {
        return maxAttempts;
    }

    public void setMaxAttempts(Integer maxAttempts) {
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
}
