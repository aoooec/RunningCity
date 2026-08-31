package com.runningcity.report.job.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "runningcity.ai.recovery")
public class AiRecoveryProperties {
    private AiRecoveryMode mode = AiRecoveryMode.LEGACY;
    private Integer maxAttempts;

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
}
