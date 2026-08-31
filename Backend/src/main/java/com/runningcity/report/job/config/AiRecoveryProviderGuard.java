package com.runningcity.report.job.config;

import com.runningcity.report.job.port.AiModelPort;
import org.springframework.beans.factory.SmartInitializingSingleton;

import java.time.Duration;
import java.util.List;

public final class AiRecoveryProviderGuard implements SmartInitializingSingleton {
    private final List<AiModelPort> ports;
    private final AiRecoveryProperties properties;

    public AiRecoveryProviderGuard(
            List<AiModelPort> ports,
            AiRecoveryProperties properties
    ) {
        this.ports = List.copyOf(ports);
        this.properties = properties;
    }

    @Override
    public void afterSingletonsInstantiated() {
        if (ports.size() != 1) {
            throw new IllegalStateException(
                    "RECOVERY_CONTRACT requires exactly one AiModelPort"
            );
        }
        requirePositive(properties.getProviderTimeout(), "provider-timeout");
        requirePositive(properties.getLeaseDuration(), "lease-duration");
        requirePositive(properties.getPollInterval(), "poll-interval");
        Integer attempts = properties.getMaxAttempts();
        List<Duration> backoff = properties.getBackoff();
        if (attempts == null || attempts < 1 || attempts > 10
                || backoff.size() != attempts - 1) {
            throw new IllegalStateException(
                    "RECOVERY_CONTRACT requires one backoff per retry"
            );
        }
        backoff.forEach(value -> requirePositive(value, "backoff"));
        if (properties.getWorkerId() == null || properties.getWorkerId().isBlank()) {
            throw new IllegalStateException("RECOVERY_CONTRACT requires worker-id");
        }
        if (!properties.getLeaseDuration().minus(properties.getProviderTimeout()).isPositive()) {
            throw new IllegalStateException("lease-duration must exceed provider-timeout");
        }
    }

    private void requirePositive(Duration value, String field) {
        if (value == null || value.isZero() || value.isNegative()) {
            throw new IllegalStateException(field + " must be positive");
        }
    }
}
