package com.runningcity.report.job.port;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

/** Default-OFF type router; production configuration deliberately does not instantiate it. */
public final class AiModelTypeRouter implements AiModelPort {
    private final AiModelPort legacy;
    private final AiModelPort coaching;

    public AiModelTypeRouter(AiModelPort legacy, AiModelPort coaching) {
        this.legacy = Objects.requireNonNull(legacy, "legacy");
        this.coaching = Objects.requireNonNull(coaching, "coaching");
    }

    @Override
    public AiModelResult generate(AiModelRequest request, Duration timeout) {
        return route(request).generate(request, timeout);
    }

    @Override
    public AiPreparedCall prepare(AiModelRequest request) {
        return route(request).prepare(request);
    }

    @Override
    public Optional<AiProviderRequestAudit> requestAudit(AiModelRequest request) {
        return route(request).requestAudit(request);
    }

    private AiModelPort route(AiModelRequest request) {
        return switch (request.inputKind()) {
            case "V1_REPORT_COMPAT" -> legacy;
            case "RUN_COACHING_V1" -> coaching;
            default -> throw new AiModelFailure(AiModelFailure.Kind.PERMANENT);
        };
    }
}
