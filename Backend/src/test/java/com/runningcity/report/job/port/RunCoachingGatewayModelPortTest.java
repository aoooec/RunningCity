package com.runningcity.report.job.port;

import com.runningcity.report.coaching.envelope.DistanceEnvelopeResult;
import com.runningcity.report.coaching.input.RunCoachingInputV1;
import com.runningcity.report.coaching.provider.CoachingProviderRequestProjector;
import com.runningcity.report.provider.ProviderFailure;
import com.runningcity.report.provider.ProviderFailureCode;
import com.runningcity.report.provider.RetryAfterObservation;
import com.runningcity.report.provider.ProviderValidationDetailCode;
import com.runningcity.report.job.domain.AiJobFailurePhase;
import com.runningcity.report.provider.gateway.ProviderCallException;
import com.runningcity.report.provider.gateway.ProviderCallSpec;
import com.runningcity.report.provider.gateway.ProviderCoachingGateway;
import com.runningcity.report.provider.gateway.ProviderResponseMetadata;
import com.runningcity.report.provider.gateway.ProviderTransport;
import com.runningcity.report.provider.gateway.ProviderTransportResult;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class RunCoachingGatewayModelPortTest {
    @Test
    void typedRouteUsesBoundedProjectionAndReturnsOnlyValidatedCoachingResult() {
        CapturingTransport transport = new CapturingTransport();
        RunCoachingGatewayModelPort port = new RunCoachingGatewayModelPort(
                ignored -> input(), new CoachingProviderRequestProjector(),
                new ProviderCoachingGateway(transport)
        );
        AiModelResult result = port.generate(request(), Duration.ofSeconds(1));

        assertNotNull(result.coachingResult());
        assertEquals("gpt-fake", result.model());
        assertEquals(1, transport.calls);
        AiProviderRequestAudit audit = port.requestAudit(request()).orElseThrow();
        assertEquals("1", audit.schemaVersion());
        assertEquals("RUN_COACHING_PROMPT_V1", audit.promptVersion());
        assertEquals(64, audit.outboundSha256().length());
        String prompt = transport.spec.prompt();
        assertFalse(prompt.contains("session"));
        assertFalse(prompt.contains("snapshot"));
        assertFalse(prompt.contains("aaaaaaaa"));
        assertFalse(prompt.contains("1700000000"));
        assertEquals("run_coaching_proposal_v1", transport.spec.outputSchema().name());
    }

    @Test
    void retryableGatewayFailureMapsToExistingWorkerFailureKind() {
        ProviderTransport failure = ignored -> { throw new ProviderCallException(new ProviderFailure(
                ProviderFailureCode.HTTP_429, true, RetryAfterObservation.unavailable())); };
        RunCoachingGatewayModelPort port = new RunCoachingGatewayModelPort(
                ignored -> input(), new CoachingProviderRequestProjector(), new ProviderCoachingGateway(failure)
        );
        AiModelFailure thrown = assertThrows(AiModelFailure.class,
                () -> port.generate(request(), Duration.ofSeconds(1)));
        assertEquals(com.runningcity.report.job.domain.AiJobErrorCode.PROVIDER_RATE_LIMIT,
                thrown.errorCode());
    }

    @Test
    void domainValidationDetailSurvivesTheModelPortBoundary() {
        ProviderTransport failure = ignored -> {
            throw new ProviderCallException(new ProviderFailure(
                    ProviderFailureCode.VALIDATION_DOMAIN, false,
                    RetryAfterObservation.unavailable(),
                    ProviderValidationDetailCode.TARGET_RANGE
            ));
        };
        RunCoachingGatewayModelPort port = new RunCoachingGatewayModelPort(
                ignored -> input(), new CoachingProviderRequestProjector(),
                new ProviderCoachingGateway(failure)
        );

        AiModelFailure thrown = assertThrows(
                AiModelFailure.class,
                () -> port.generate(request(), Duration.ofSeconds(1))
        );

        assertEquals(com.runningcity.report.job.domain.AiJobErrorCode.VALIDATION_DOMAIN,
                thrown.errorCode());
        assertEquals(AiJobFailurePhase.DOMAIN, thrown.phase());
        assertEquals(ProviderValidationDetailCode.TARGET_RANGE,
                thrown.validationDetailCode());
        assertFalse(thrown.unexpectedInternal());
        assertEquals("VALIDATION_DOMAIN", thrown.getMessage());
    }

    private AiModelRequest request() {
        return new AiModelRequest("RUN_COACHING_V1", 1, "a".repeat(64), "{}", 1);
    }

    private RunCoachingInputV1 input() {
        return new RunCoachingInputV1(91, 101, 301, Instant.ofEpochSecond(1_700_000_000L), (short) 1,
                "a".repeat(64), 201, "RCV2-DISTANCE-SNAPSHOT-001", RunCoachingInputV1.DistanceStatus.AVAILABLE,
                "NONE", 5000L, "RCV2-COACHING-READINESS-001",
                new RunCoachingInputV1.Reflection("SUBMITTED", Instant.ofEpochSecond(1_700_000_100L), 1,
                        Instant.ofEpochSecond(1_700_000_100L), 3, 2), RunCoachingInputV1.Anchor.notApplicable(),
                DistanceEnvelopeResult.envelope(DistanceEnvelopeResult.Direction.INCREASE_ALLOWED, 5000, 5500));
    }

    private static final class CapturingTransport implements ProviderTransport {
        private int calls;
        private ProviderCallSpec spec;
        @Override public ProviderTransportResult execute(ProviderCallSpec call) {
            calls++; spec = call;
            String body = "{\"output_kind\":\"RUN_COACHING_RESULT\",\"schema_version\":1,\"result_kind\":\"PROPOSAL\",\"report\":{\"text\":\"안전하게 이어가세요\",\"evidence_refs\":[\"CURRENT_DISTANCE_OUTCOME\"]},\"proposal\":{\"metric\":\"DISTANCE\",\"operator\":\"GTE\",\"unit\":\"METRES\",\"target_metres\":5000,\"reason\":\"범위 안입니다\",\"evidence_refs\":[\"CURRENT_DISTANCE_OUTCOME\"]}}";
            return new ProviderTransportResult(body.getBytes(StandardCharsets.UTF_8),
                    new ProviderResponseMetadata("gpt-fake", null, 1L, 2L, 3L, 4L));
        }
    }
}
