package com.runningcity.report.provider.springai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.runningcity.report.coaching.envelope.DistanceEnvelopeResult;
import com.runningcity.report.coaching.input.RunCoachingInputV1;
import com.runningcity.report.coaching.output.RunCoachingOutputV1;
import com.runningcity.report.provider.ProviderFailureCode;
import com.runningcity.report.provider.RetryAfterObservation;
import com.runningcity.report.provider.gateway.ProviderCallException;
import com.runningcity.report.provider.gateway.ProviderCoachingGateway;
import com.runningcity.report.provider.gateway.ProviderCoachingResult;
import com.runningcity.report.provider.spike.LoopbackOpenAiFakeServer;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.env.PropertySource;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpringAiSpikeTransportTest {
    private static final Path FIXTURE = Path.of(
            "..", "docs", "v2", "fixtures", "provider-adapter-spike-001.json"
    );
    private static final String PROMPT_CANARY = "private-prompt-user-918273";
    private static final String ERROR_CANARY = "private-provider-error-body";
    private static final String API_KEY_CANARY = "private-api-key-192837";
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void checkedInHttpMatrixMapsStableFailuresWithoutLibraryRetries() throws Exception {
        JsonNode fixture = mapper.readTree(FIXTURE.toFile());
        try (LoopbackOpenAiFakeServer server = new LoopbackOpenAiFakeServer(
                LoopbackOpenAiFakeServer.ApiFamily.CHAT_COMPLETIONS
        )) {
            ProviderCoachingGateway gateway = gateway(server, Duration.ofSeconds(2));
            for (JsonNode scenario : fixture.path("http_cases")) {
                server.use(LoopbackOpenAiFakeServer.Scenario.http(
                        scenario.path("status").asInt(),
                        scenario.has("retry_after") ? scenario.path("retry_after").asText() : null
                ));

                ProviderCallException failure = expectFailure(
                        gateway, reportOnlyInput(), scenario.path("expected_code").asText()
                );

                assertEquals(scenario.path("retryable").asBoolean(),
                        failure.failure().retryable(), scenario.toString());
                assertEquals(1, server.calls(), scenario.toString());
                assertStableAndPrivate(failure);
                if (scenario.has("retry_after_state")) {
                    assertEquals(
                            RetryAfterObservation.State.valueOf(
                                    scenario.path("retry_after_state").asText()
                            ),
                            failure.failure().retryAfter().state()
                    );
                    assertEquals(scenario.path("retry_after_seconds").asLong(),
                            failure.failure().retryAfter().delaySeconds());
                } else {
                    assertEquals(RetryAfterObservation.State.UNAVAILABLE,
                            failure.failure().retryAfter().state());
                }
            }
        }
    }

    @Test
    void successUsesNativeStrictSchemaAndRetainsOnlyNeutralMetadata() throws Exception {
        try (LoopbackOpenAiFakeServer server = new LoopbackOpenAiFakeServer(
                LoopbackOpenAiFakeServer.ApiFamily.CHAT_COMPLETIONS
        )) {
            ProviderCoachingGateway gateway = gateway(server, Duration.ofSeconds(2));

            server.use(LoopbackOpenAiFakeServer.Scenario.output(validProposal()));
            ProviderCoachingResult proposal = gateway.generate(proposalInput(), PROMPT_CANARY);
            assertEquals(RunCoachingOutputV1.ResultKind.PROPOSAL,
                    proposal.output().output().resultKind());
            assertEquals(1, server.calls());
            assertStrictSchemaRequest(server, "run_coaching_proposal_v1");

            server.use(LoopbackOpenAiFakeServer.Scenario.output(validReportOnly()));
            ProviderCoachingResult report = gateway.generate(reportOnlyInput(), PROMPT_CANARY);
            assertEquals(RunCoachingOutputV1.ResultKind.REPORT_ONLY,
                    report.output().output().resultKind());
            assertEquals("gpt-fake", report.metadata().model());
            assertNull(report.metadata().providerRequestId());
            assertEquals(11L, report.metadata().inputTokens());
            assertEquals(7L, report.metadata().outputTokens());
            assertEquals(18L, report.metadata().totalTokens());
            assertTrue(report.metadata().latencyMillis() >= 0L);
            assertEquals(1, server.calls());
            assertStrictSchemaRequest(server, "run_coaching_report_only_v1");
            assertFalse(report.toString().contains(PROMPT_CANARY));
            assertFalse(report.toString().contains("편안하게"));
        }
    }

    @Test
    void sharedGatewayRejectsMalformedAndDomainInvalidOutputWithoutRepairCalls() throws Exception {
        try (LoopbackOpenAiFakeServer server = new LoopbackOpenAiFakeServer(
                LoopbackOpenAiFakeServer.ApiFamily.CHAT_COMPLETIONS
        )) {
            ProviderCoachingGateway gateway = gateway(server, Duration.ofSeconds(2));

            server.use(LoopbackOpenAiFakeServer.Scenario.output("{"));
            expectFailure(gateway, reportOnlyInput(), "VALIDATION_SCHEMA");
            assertEquals(1, server.calls());

            server.use(LoopbackOpenAiFakeServer.Scenario.output(outOfEnvelopeProposal()));
            expectFailure(gateway, proposalInput(), "VALIDATION_DOMAIN");
            assertEquals(1, server.calls());
        }
    }

    @Test
    void terminalResponsesMapIncludingStructuredRefusal() throws Exception {
        try (LoopbackOpenAiFakeServer server = new LoopbackOpenAiFakeServer(
                LoopbackOpenAiFakeServer.ApiFamily.CHAT_COMPLETIONS
        )) {
            ProviderCoachingGateway gateway = gateway(server, Duration.ofSeconds(2));

            server.use(LoopbackOpenAiFakeServer.Scenario.incomplete(validReportOnly()));
            expectFailure(gateway, reportOnlyInput(), "INCOMPLETE");
            assertEquals(1, server.calls());

            server.use(LoopbackOpenAiFakeServer.Scenario.contentMissing());
            expectFailure(gateway, reportOnlyInput(), "CONTENT_MISSING");
            assertEquals(1, server.calls());

            server.use(LoopbackOpenAiFakeServer.Scenario.refusal());
            ProviderCallException refusal = expectFailure(
                    gateway, reportOnlyInput(), "REFUSAL"
            );
            assertEquals(ProviderFailureCode.REFUSAL, refusal.failure().code());
            assertFalse(refusal.toString().contains("private-refusal-body"));
            assertEquals(1, server.calls());
        }
    }

    @Test
    void transportFailuresRemainBoundedToOneObservedRequest() throws Exception {
        try (LoopbackOpenAiFakeServer server = new LoopbackOpenAiFakeServer(
                LoopbackOpenAiFakeServer.ApiFamily.CHAT_COMPLETIONS
        )) {
            server.use(LoopbackOpenAiFakeServer.Scenario.connectionDrop());
            ProviderCoachingGateway connectionGateway = gateway(server, Duration.ofSeconds(2));
            expectFailure(connectionGateway, reportOnlyInput(), "TRANSPORT_CONNECTION");
            assertEquals(1, server.calls());

            server.use(LoopbackOpenAiFakeServer.Scenario.delayed(
                    validReportOnly(), Duration.ofMillis(500)
            ));
            ProviderCoachingGateway timeoutGateway = gateway(server, Duration.ofMillis(100));
            expectFailure(timeoutGateway, reportOnlyInput(), "TRANSPORT_TIMEOUT");
            assertEquals(1, server.calls());
        }
    }

    @Test
    void splitReadTimeoutAllowsTheSameSlowSuccessfulResponse()
            throws Exception {
        try (LoopbackOpenAiFakeServer server = new LoopbackOpenAiFakeServer(
                LoopbackOpenAiFakeServer.ApiFamily.CHAT_COMPLETIONS
        )) {
            server.use(LoopbackOpenAiFakeServer.Scenario.delayed(
                    validReportOnly(), Duration.ofSeconds(11)
            ));
            ProviderCoachingGateway gateway = new ProviderCoachingGateway(
                    SpringAiSpikeTransport.loopbackOnly(
                            server.origin(), API_KEY_CANARY, "gpt-fake",
                            Duration.ofSeconds(5), Duration.ofSeconds(90)
                    )
            );

            ProviderCoachingResult result = gateway.generate(reportOnlyInput(), PROMPT_CANARY);

            assertEquals(RunCoachingOutputV1.ResultKind.REPORT_ONLY,
                    result.output().output().resultKind());
            assertEquals(1, server.calls());
        }
    }

    @Test
    void spikeCannotTargetARealProviderEndpoint() {
        assertThrows(IllegalArgumentException.class, () ->
                SpringAiSpikeTransport.loopbackOnly(
                        "https://api.openai.com", "not-a-real-key", "gpt-fake",
                        Duration.ofSeconds(1)
                )
        );
    }

    @Test
    void narrowRestClientLogOverrideKeepsPromptPrivateWhileWebDebugRemainsEnabled()
            throws Exception {
        Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
        Logger webLogger = (Logger) LoggerFactory.getLogger("org.springframework.web");
        Logger restClientLogger = (Logger) LoggerFactory.getLogger(
                "org.springframework.web.client.DefaultRestClient"
        );
        Level previousWebLevel = webLogger.getLevel();
        Level previousLevel = restClientLogger.getLevel();
        ListAppender<ILoggingEvent> captured = new ListAppender<>();
        captured.start();
        root.addAppender(captured);
        webLogger.setLevel(Level.DEBUG);
        restClientLogger.setLevel(Level.INFO);
        ProviderCallException failure;
        try (LoopbackOpenAiFakeServer server = new LoopbackOpenAiFakeServer(
                LoopbackOpenAiFakeServer.ApiFamily.CHAT_COMPLETIONS
        )) {
            SpringAiSpikeTransport transport = SpringAiSpikeTransport.loopbackOnly(
                    server.origin(), API_KEY_CANARY, "gpt-fake", Duration.ofSeconds(2)
            );
            ProviderCoachingGateway gateway = new ProviderCoachingGateway(transport);
            server.use(LoopbackOpenAiFakeServer.Scenario.output(validReportOnly()));
            gateway.generate(reportOnlyInput(), PROMPT_CANARY);
            server.use(LoopbackOpenAiFakeServer.Scenario.http(500, null));
            failure = assertThrows(ProviderCallException.class,
                    () -> gateway.generate(reportOnlyInput(), PROMPT_CANARY));
        } finally {
            webLogger.setLevel(previousWebLevel);
            restClientLogger.setLevel(previousLevel);
            root.detachAppender(captured);
            captured.stop();
        }
        String logs = captured.list.stream()
                .map(ILoggingEvent::getFormattedMessage)
                .reduce("", (left, right) -> left + "\n" + right);
        assertFalse(logs.contains(PROMPT_CANARY));
        assertFalse(logs.contains(ERROR_CANARY));
        assertFalse(logs.contains(API_KEY_CANARY));
        assertFalse(logs.contains("편안하게"));
        assertPrivateCanariesAbsent(failure.toString());
    }

    @Test
    void applicationConfigurationKeepsProviderHttpLoggingProductionSafe() throws Exception {
        PropertySource<?> source = new YamlPropertySourceLoader()
                .load("application", new ClassPathResource("application.yml"))
                .getFirst();

        assertEquals("INFO", source.getProperty("logging.level.org.springframework.web"));
        assertEquals("INFO", source.getProperty(
                "logging.level.org.springframework.web.client.DefaultRestClient"
        ));
    }

    private ProviderCoachingGateway gateway(
            LoopbackOpenAiFakeServer server,
            Duration timeout
    ) {
        return new ProviderCoachingGateway(SpringAiSpikeTransport.loopbackOnly(
                server.origin(), API_KEY_CANARY, "gpt-fake", timeout
        ));
    }

    private void assertPrivateCanariesAbsent(String value) {
        assertFalse(value.contains(PROMPT_CANARY));
        assertFalse(value.contains(ERROR_CANARY));
        assertFalse(value.contains(API_KEY_CANARY));
        assertFalse(value.contains("편안하게"));
    }

    private ProviderCallException expectFailure(
            ProviderCoachingGateway gateway,
            RunCoachingInputV1 input,
            String expectedCode
    ) {
        ProviderCallException failure = assertThrows(
                ProviderCallException.class,
                () -> gateway.generate(input, PROMPT_CANARY)
        );
        assertEquals(ProviderFailureCode.valueOf(expectedCode), failure.failure().code());
        assertEquals(expectedCode, failure.getMessage());
        assertNull(failure.getCause());
        return failure;
    }

    private void assertStableAndPrivate(ProviderCallException failure) {
        assertFalse(failure.toString().contains(PROMPT_CANARY));
        assertFalse(failure.toString().contains(ERROR_CANARY));
        assertFalse(failure.failure().toString().contains(ERROR_CANARY));
    }

    private void assertStrictSchemaRequest(
            LoopbackOpenAiFakeServer server,
            String expectedName
    ) throws Exception {
        assertEquals("/v1/chat/completions", server.lastPath());
        JsonNode request = mapper.readTree(server.lastRequestBody());
        JsonNode jsonSchema = request.path("response_format").path("json_schema");
        assertEquals("json_schema", request.path("response_format").path("type").asText());
        assertEquals(expectedName, jsonSchema.path("name").asText());
        assertTrue(jsonSchema.path("strict").asBoolean());
        assertEquals("object", jsonSchema.path("schema").path("type").asText());
        assertTrue(jsonSchema.path("schema").path("additionalProperties").isBoolean());
        assertFalse(jsonSchema.path("schema").path("additionalProperties").asBoolean());
        assertTrue(server.lastRequestBody().contains(PROMPT_CANARY));
    }

    private RunCoachingInputV1 proposalInput() {
        return input(DistanceEnvelopeResult.envelope(
                DistanceEnvelopeResult.Direction.INCREASE_ALLOWED, 5_000L, 5_500L
        ));
    }

    private RunCoachingInputV1 reportOnlyInput() {
        return input(DistanceEnvelopeResult.reportOnly(
                DistanceEnvelopeResult.NoProposalReason.DISTANCE_MISSING
        ));
    }

    private RunCoachingInputV1 input(DistanceEnvelopeResult envelope) {
        boolean available = envelope.decisionKind()
                == DistanceEnvelopeResult.DecisionKind.ENVELOPE;
        return new RunCoachingInputV1(
                1L, 2L, 3L, Instant.ofEpochSecond(1_700_000_000L), (short) 1,
                "a".repeat(64), 4L, "RCV2-DISTANCE-SNAPSHOT-001",
                available ? RunCoachingInputV1.DistanceStatus.AVAILABLE
                        : RunCoachingInputV1.DistanceStatus.MISSING,
                available ? "AVAILABLE" : "DISTANCE_MISSING",
                available ? 5_000L : null,
                "RCV2-COACHING-READINESS-001",
                new RunCoachingInputV1.Reflection(
                        "SKIPPED", Instant.ofEpochSecond(1_700_000_100L),
                        null, null, null, null
                ),
                RunCoachingInputV1.Anchor.notApplicable(),
                envelope
        );
    }

    private String validProposal() {
        return "{\"output_kind\":\"RUN_COACHING_RESULT\","
                + "\"schema_version\":1,\"result_kind\":\"PROPOSAL\","
                + "\"report\":{\"text\":\"안정적으로 이어가세요.\","
                + "\"evidence_refs\":[\"CURRENT_DISTANCE_OUTCOME\"]},"
                + "\"proposal\":{\"metric\":\"DISTANCE\",\"operator\":\"GTE\","
                + "\"unit\":\"METRES\",\"target_metres\":5000,"
                + "\"reason\":\"검증된 범위입니다.\","
                + "\"evidence_refs\":[\"CURRENT_DISTANCE_OUTCOME\"]}}";
    }

    private String outOfEnvelopeProposal() {
        return validProposal().replace("\"target_metres\":5000", "\"target_metres\":5600");
    }

    private String validReportOnly() {
        return "{\"output_kind\":\"RUN_COACHING_RESULT\","
                + "\"schema_version\":1,\"result_kind\":\"REPORT_ONLY\","
                + "\"report\":{\"text\":\"편안하게 이어가세요.\","
                + "\"evidence_refs\":[\"CURRENT_DISTANCE_OUTCOME\"]}}";
    }
}
