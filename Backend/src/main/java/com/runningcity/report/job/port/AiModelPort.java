package com.runningcity.report.job.port;

import java.time.Duration;
import java.util.Optional;

@FunctionalInterface
public interface AiModelPort {
    AiModelResult generate(AiModelRequest request, Duration timeout);

    default Optional<AiProviderRequestAudit> requestAudit(AiModelRequest request) {
        return Optional.empty();
    }
}
