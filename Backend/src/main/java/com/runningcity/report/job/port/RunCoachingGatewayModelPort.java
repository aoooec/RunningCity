package com.runningcity.report.job.port;

import com.runningcity.report.coaching.input.RunCoachingInputV1;
import com.runningcity.report.coaching.provider.CoachingProviderRequestProjector;
import com.runningcity.report.provider.ProviderFailureCode;
import com.runningcity.report.provider.ProviderFailure;
import com.runningcity.report.job.domain.AiJobErrorCode;
import com.runningcity.report.job.domain.AiJobFailurePhase;
import com.runningcity.report.provider.gateway.ProviderCallException;
import com.runningcity.report.provider.gateway.ProviderCoachingGateway;
import com.runningcity.report.provider.gateway.ProviderCoachingResult;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

/** Bridges the approved Spring-backed gateway without exposing its types to the worker. */
public final class RunCoachingGatewayModelPort implements AiModelPort {
    private final RunCoachingInputResolver resolver;
    private final CoachingProviderRequestProjector projector;
    private final ProviderCoachingGateway gateway;

    public RunCoachingGatewayModelPort(
            RunCoachingInputResolver resolver,
            CoachingProviderRequestProjector projector,
            ProviderCoachingGateway gateway
    ) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.projector = Objects.requireNonNull(projector, "projector");
        this.gateway = Objects.requireNonNull(gateway, "gateway");
    }

    @Override
    public AiModelResult generate(AiModelRequest request, Duration timeout) {
        return prepare(request).execute(timeout);
    }

    @Override
    public AiPreparedCall prepare(AiModelRequest request) {
        if (!"RUN_COACHING_V1".equals(request.inputKind())) {
            throw new AiModelFailure(AiModelFailure.Kind.PERMANENT);
        }
        RunCoachingInputV1 input = resolver.resolve(request);
        var projected = projector.project(input);
        AiProviderRequestAudit audit = new AiProviderRequestAudit(
                projected.schemaVersion(), projected.promptVersion(), projected.sha256());
        return new AiPreparedCall() {
            @Override public Optional<AiProviderRequestAudit> audit() { return Optional.of(audit); }
            @Override public AiModelResult execute(Duration timeout) {
                try {
                    ProviderCoachingResult result = gateway.generate(input,
                            new String(projected.utf8(), java.nio.charset.StandardCharsets.UTF_8));
                    String model = result.metadata().model() == null ? "spring-ai-openai" : result.metadata().model();
                    return AiModelResult.coaching(model, result);
                } catch (ProviderCallException failure) {
                    throw map(failure.failure());
                }
            }
        };
    }

    @Override
    public Optional<AiProviderRequestAudit> requestAudit(AiModelRequest request) {
        return prepare(request).audit();
    }

    private AiModelFailure map(ProviderFailure failure) {
        ProviderFailureCode code = failure.code();
        return switch (code) {
            case TRANSPORT_TIMEOUT, HTTP_408 -> new AiModelFailure(AiModelFailure.Kind.TIMEOUT);
            case HTTP_429 -> new AiModelFailure(AiModelFailure.Kind.RATE_LIMIT);
            case HTTP_500, HTTP_502, HTTP_503, HTTP_504 -> new AiModelFailure(AiModelFailure.Kind.SERVER_5XX);
            case TRANSPORT_CONNECTION -> new AiModelFailure(AiModelFailure.Kind.TEMPORARY_INFRASTRUCTURE);
            case CONTENT_MISSING -> mapped(
                    AiJobErrorCode.BLANK_RESPONSE, AiJobFailurePhase.SCHEMA,
                    failure, false
            );
            case VALIDATION_SCHEMA -> mapped(
                    AiJobErrorCode.VALIDATION_SCHEMA, AiJobFailurePhase.SCHEMA,
                    failure, false
            );
            case VALIDATION_DOMAIN -> mapped(
                    AiJobErrorCode.VALIDATION_DOMAIN, AiJobFailurePhase.DOMAIN,
                    failure, false
            );
            case ADAPTER_INTERNAL -> mapped(
                    AiJobErrorCode.PROVIDER_PERMANENT, AiJobFailurePhase.RESPONSE,
                    failure, true
            );
            default -> mapped(
                    AiJobErrorCode.PROVIDER_PERMANENT, AiJobFailurePhase.RESPONSE,
                    failure, false
            );
        };
    }

    private AiModelFailure mapped(
            AiJobErrorCode errorCode,
            AiJobFailurePhase phase,
            ProviderFailure failure,
            boolean unexpectedInternal
    ) {
        return new AiModelFailure(
                AiModelFailure.Kind.PERMANENT, errorCode, phase,
                failure.validationDetailCode(), unexpectedInternal
        );
    }
}
