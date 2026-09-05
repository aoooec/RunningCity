package com.runningcity.report.job.port;

import java.time.Duration;
import java.util.Optional;

@FunctionalInterface
public interface AiModelPort {
    AiModelResult generate(AiModelRequest request, Duration timeout);

    default AiPreparedCall prepare(AiModelRequest request) {
        return new AiPreparedCall() {
            @Override public Optional<AiProviderRequestAudit> audit() { return requestAudit(request); }
            @Override public AiModelResult execute(Duration timeout) { return generate(request, timeout); }
        };
    }

    default Optional<AiProviderRequestAudit> requestAudit(AiModelRequest request) {
        return Optional.empty();
    }
}
