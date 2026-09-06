package com.runningcity.report.provider.gateway;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.runningcity.report.coaching.envelope.DistanceEnvelopeResult;
import com.runningcity.report.coaching.input.RunCoachingInputV1;
import com.runningcity.report.coaching.output.RunCoachingOutputV1;
import com.runningcity.report.coaching.output.CoachingOutputValidationException;
import com.runningcity.report.provider.ProviderFailureCode;
import com.runningcity.report.provider.ProviderValidationDetailCode;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProviderGatewayContractTest {
    private static final Path FIXTURE = Path.of(
            "..", "docs", "v2", "fixtures", "provider-schema-projection-001.json"
    );
    private static final Set<String> FORBIDDEN_PROVIDER_SCHEMA_KEYWORDS = Set.of(
            "oneOf", "anyOf", "allOf", "const", "minimum", "maximum", "multipleOf",
            "minItems", "maxItems", "uniqueItems", "contains",
            "minLength", "maxLength", "pattern", "format"
    );
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void checkedInSchemasAreClosedRootObjectsWithinTheApprovedStrictSubset() throws Exception {
        JsonNode fixture = mapper.readTree(FIXTURE.toFile());
        assertEquals(ProviderOutputSchemaSelector.CONTRACT_VERSION,
                fixture.path("contract_version").asText());
        assertEquals(2, fixture.path("schemas").size());

        for (JsonNode expected : fixture.path("schemas")) {
            String resource = expected.path("resource").asText();
            byte[] schemaBytes = Files.readAllBytes(Path.of(
                    "src", "main", "resources", resource.substring(1)
            ));
            JsonNode schema = mapper.readTree(schemaBytes);
            assertEquals(expected.path("sha256").asText(), sha256(schemaBytes));
            assertEquals("object", schema.path("type").asText());
            assertEquals(expectedFields(expected.path("root_required")),
                    expectedFields(schema.path("required")));
            assertClosedObjectsAndArrayItems(schema);
            assertNoForbiddenKeyword(schema);
        }
    }

    @Test
    void frozenEnvelopeSelectsExactlyOneStableSchemaBranch() {
        ProviderOutputSchemaSelector selector = new ProviderOutputSchemaSelector();
        ProviderOutputSchema proposal = selector.select(proposalInput());
        ProviderOutputSchema reportOnly = selector.select(reportOnlyInput());

        assertEquals(ProviderOutputSchemaSelector.PROPOSAL_NAME, proposal.name());
        assertEquals(RunCoachingOutputV1.ResultKind.PROPOSAL, proposal.resultKind());
        assertTrue(proposal.jsonSchema().contains("\"proposal\""));
        assertEquals(ProviderOutputSchemaSelector.REPORT_ONLY_NAME, reportOnly.name());
        assertEquals(RunCoachingOutputV1.ResultKind.REPORT_ONLY, reportOnly.resultKind());
        assertFalse(reportOnly.jsonSchema().contains("\"proposal\""));
    }

    @Test
    void checkedInGatewayMatrixAlwaysUsesOneTransportCallAndSharedValidation() throws Exception {
        JsonNode fixture = mapper.readTree(FIXTURE.toFile());
        for (JsonNode scenario : fixture.path("gateway_cases")) {
            CountingTransport transport = new CountingTransport(
                    scenario.path("raw_output").asText().getBytes(StandardCharsets.UTF_8)
            );
            ProviderCoachingGateway gateway = new ProviderCoachingGateway(transport);
            RunCoachingInputV1 input = "PROPOSAL".equals(
                    scenario.path("input_branch").asText()
            ) ? proposalInput() : reportOnlyInput();

            if ("SUCCESS".equals(scenario.path("outcome").asText())) {
                ProviderCoachingResult result = gateway.generate(input, "private prompt");
                assertEquals(scenario.path("input_branch").asText(),
                        result.output().output().resultKind().name());
            } else {
                ProviderCallException failure = assertThrows(
                        ProviderCallException.class,
                        () -> gateway.generate(input, "private prompt")
                );
                assertEquals(
                        ProviderFailureCode.valueOf(scenario.path("outcome").asText()),
                        failure.failure().code(),
                        scenario.path("name").asText()
                );
                assertFalse(failure.failure().retryable());
            }
            assertEquals(1, transport.calls.get(), scenario.path("name").asText());
            assertEquals(scenario.path("input_branch").asText(),
                    transport.lastSpec.outputSchema().resultKind().name());
        }
    }

    @Test
    void successfulResultRetainsNeutralMetadataWithoutAccidentalSensitiveToString() {
        String raw = validReportOnly();
        byte[] source = raw.getBytes(StandardCharsets.UTF_8);
        ProviderResponseMetadata metadata = new ProviderResponseMetadata(
                "fake-model", "provider-request-secret", 11L, 7L, 18L, 23L
        );
        ProviderTransportResult transportResult = new ProviderTransportResult(source, metadata);
        source[0] = 'x';
        CountingTransport transport = new CountingTransport(transportResult);

        ProviderCoachingResult result = new ProviderCoachingGateway(transport).generate(
                reportOnlyInput(), "private prompt"
        );

        assertEquals("fake-model", result.metadata().model());
        assertEquals("provider-request-secret", result.metadata().providerRequestId());
        assertEquals(18L, result.metadata().totalTokens());
        assertEquals(23L, result.metadata().latencyMillis());
        assertFalse(result.toString().contains("편안하게"));
        assertFalse(result.toString().contains("provider-request-secret"));
        assertFalse(metadata.toString().contains("provider-request-secret"));
    }

    @Test
    void unexpectedTransportFailureAndValidationFailureExposeOnlyStableCodes() {
        String promptCanary = "private-prompt-user-918273";
        String rawCanary = "private-provider-body-user-827364";
        AtomicInteger calls = new AtomicInteger();
        ProviderTransport unsafeFailure = call -> {
            calls.incrementAndGet();
            throw new IllegalStateException(call.prompt() + rawCanary);
        };
        ProviderCallException internal = assertThrows(
                ProviderCallException.class,
                () -> new ProviderCoachingGateway(unsafeFailure).generate(
                        reportOnlyInput(), promptCanary
                )
        );
        assertEquals(ProviderFailureCode.ADAPTER_INTERNAL, internal.failure().code());
        assertEquals("ADAPTER_INTERNAL", internal.getMessage());
        assertTrue(internal.getCause() == null);
        assertFalse(internal.toString().contains(promptCanary));
        assertFalse(internal.toString().contains(rawCanary));
        assertEquals(1, calls.get());

        CountingTransport invalid = new CountingTransport(
                ("{\"output_kind\":\"RUN_COACHING_RESULT\","
                        + "\"schema_version\":1,\"result_kind\":\"REPORT_ONLY\","
                        + "\"report\":{\"text\":\"" + rawCanary
                        + "\",\"evidence_refs\":[]}}").getBytes(StandardCharsets.UTF_8)
        );
        ProviderCallException validation = assertThrows(
                ProviderCallException.class,
                () -> new ProviderCoachingGateway(invalid).generate(
                        reportOnlyInput(), promptCanary
                )
        );
        assertEquals(ProviderFailureCode.VALIDATION_DOMAIN, validation.failure().code());
        assertEquals(
                ProviderValidationDetailCode.OUTPUT_EVIDENCE,
                validation.failure().validationDetailCode()
        );
        assertEquals("VALIDATION_DOMAIN", validation.getMessage());
        assertFalse(validation.toString().contains(promptCanary));
        assertFalse(validation.toString().contains(rawCanary));
        assertFalse(invalid.lastSpec.toString().contains(promptCanary));
    }

    @Test
    void everyInternalValidationCodeMapsToOneAllowlistedDetail() {
        Map<CoachingOutputValidationException.ErrorCode,
                ProviderValidationDetailCode> expected = Map.ofEntries(
                Map.entry(CoachingOutputValidationException.ErrorCode.VALIDATION_RESPONSE_TOO_LARGE,
                        ProviderValidationDetailCode.RESPONSE_TOO_LARGE),
                Map.entry(CoachingOutputValidationException.ErrorCode.VALIDATION_RESPONSE_BOM,
                        ProviderValidationDetailCode.RESPONSE_BOM),
                Map.entry(CoachingOutputValidationException.ErrorCode.VALIDATION_RESPONSE_UTF8,
                        ProviderValidationDetailCode.RESPONSE_UTF8),
                Map.entry(CoachingOutputValidationException.ErrorCode.VALIDATION_RESPONSE_BLANK,
                        ProviderValidationDetailCode.RESPONSE_BLANK),
                Map.entry(CoachingOutputValidationException.ErrorCode.VALIDATION_RESPONSE_MALFORMED_JSON,
                        ProviderValidationDetailCode.RESPONSE_MALFORMED_JSON),
                Map.entry(CoachingOutputValidationException.ErrorCode.VALIDATION_RESPONSE_DUPLICATE_KEY,
                        ProviderValidationDetailCode.RESPONSE_DUPLICATE_KEY),
                Map.entry(CoachingOutputValidationException.ErrorCode.VALIDATION_RESPONSE_TRAILING_TOKEN,
                        ProviderValidationDetailCode.RESPONSE_TRAILING_TOKEN),
                Map.entry(CoachingOutputValidationException.ErrorCode.VALIDATION_RESPONSE_SHAPE,
                        ProviderValidationDetailCode.RESPONSE_SHAPE),
                Map.entry(CoachingOutputValidationException.ErrorCode.VALIDATION_OUTPUT_BRANCH,
                        ProviderValidationDetailCode.OUTPUT_BRANCH),
                Map.entry(CoachingOutputValidationException.ErrorCode.VALIDATION_OUTPUT_TEXT,
                        ProviderValidationDetailCode.OUTPUT_TEXT),
                Map.entry(CoachingOutputValidationException.ErrorCode.VALIDATION_OUTPUT_EVIDENCE,
                        ProviderValidationDetailCode.OUTPUT_EVIDENCE),
                Map.entry(CoachingOutputValidationException.ErrorCode.VALIDATION_OUTPUT_PROPOSAL_SHAPE,
                        ProviderValidationDetailCode.PROPOSAL_SHAPE),
                Map.entry(CoachingOutputValidationException.ErrorCode.VALIDATION_OUTPUT_PROPOSAL_CONSTRAINT,
                        ProviderValidationDetailCode.PROPOSAL_CONSTRAINT),
                Map.entry(CoachingOutputValidationException.ErrorCode.VALIDATION_OUTPUT_TARGET_RANGE,
                        ProviderValidationDetailCode.TARGET_RANGE),
                Map.entry(CoachingOutputValidationException.ErrorCode.VALIDATION_OUTPUT_TARGET_GRID,
                        ProviderValidationDetailCode.TARGET_GRID)
        );

        assertEquals(
                Set.of(CoachingOutputValidationException.ErrorCode.values()),
                expected.keySet()
        );
        expected.forEach((source, detail) -> assertEquals(
                detail, ProviderCoachingGateway.validationDetail(source)
        ));
    }

    @Test
    void commonGatewayRemainsFrameworkWorkerPersistenceAndSchedulingFree() throws Exception {
        Path root = Path.of("..");
        Path gateway = root.resolve(
                "Backend/src/main/java/com/runningcity/report/provider/gateway"
        );
        for (Path source : Files.list(gateway).toList()) {
            String text = Files.readString(source);
            assertFalse(text.contains("org.springframework.ai") || text.contains("com.openai"));
            assertFalse(text.contains("JdbcClient") || text.contains("@Transactional"));
            assertFalse(text.contains("Thread.sleep") || text.contains("next_attempt_at"));
            assertFalse(text.contains("Logger") || text.contains("System.out"));
        }
        assertTrue(Files.readString(root.resolve(
                "Backend/src/main/java/com/runningcity/report/job/service/AiJobWorker.java"
        )).contains("\"V1_REPORT_COMPAT\""));
    }

    private void assertClosedObjectsAndArrayItems(JsonNode node) {
        if (node.isObject()) {
            if ("object".equals(node.path("type").asText())) {
                Set<String> properties = new HashSet<>();
                node.path("properties").fieldNames().forEachRemaining(properties::add);
                assertEquals(properties, expectedFields(node.path("required")));
                assertFalse(node.path("additionalProperties").asBoolean(true));
            }
            if ("array".equals(node.path("type").asText())) {
                assertTrue(node.has("items"));
            }
            Iterator<JsonNode> children = node.elements();
            while (children.hasNext()) {
                assertClosedObjectsAndArrayItems(children.next());
            }
        } else if (node.isArray()) {
            node.forEach(this::assertClosedObjectsAndArrayItems);
        }
    }

    private void assertNoForbiddenKeyword(JsonNode node) {
        if (node.isObject()) {
            node.fieldNames().forEachRemaining(
                    name -> assertFalse(FORBIDDEN_PROVIDER_SCHEMA_KEYWORDS.contains(name), name)
            );
            node.elements().forEachRemaining(this::assertNoForbiddenKeyword);
        } else if (node.isArray()) {
            node.forEach(this::assertNoForbiddenKeyword);
        }
    }

    private Set<String> expectedFields(JsonNode fields) {
        Set<String> result = new HashSet<>();
        fields.forEach(field -> result.add(field.asText()));
        return result;
    }

    private String sha256(byte[] value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value)
            );
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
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
        return new RunCoachingInputV1(
                1L, 2L, 3L, Instant.ofEpochSecond(1_700_000_000L), (short) 1,
                "a".repeat(64), 4L, "RCV2-DISTANCE-SNAPSHOT-001",
                envelope.decisionKind() == DistanceEnvelopeResult.DecisionKind.ENVELOPE
                        ? RunCoachingInputV1.DistanceStatus.AVAILABLE
                        : RunCoachingInputV1.DistanceStatus.MISSING,
                envelope.decisionKind() == DistanceEnvelopeResult.DecisionKind.ENVELOPE
                        ? "AVAILABLE" : "DISTANCE_MISSING",
                envelope.decisionKind() == DistanceEnvelopeResult.DecisionKind.ENVELOPE
                        ? 5_000L : null,
                "RCV2-COACHING-READINESS-001",
                new RunCoachingInputV1.Reflection(
                        "SKIPPED", Instant.ofEpochSecond(1_700_000_100L),
                        null, null, null, null
                ),
                RunCoachingInputV1.Anchor.notApplicable(),
                envelope
        );
    }

    private String validReportOnly() {
        return "{\"output_kind\":\"RUN_COACHING_RESULT\","
                + "\"schema_version\":1,\"result_kind\":\"REPORT_ONLY\","
                + "\"report\":{\"text\":\"편안하게 이어가세요.\","
                + "\"evidence_refs\":[\"CURRENT_DISTANCE_OUTCOME\"]}}";
    }

    private static final class CountingTransport implements ProviderTransport {
        private final AtomicInteger calls = new AtomicInteger();
        private final ProviderTransportResult result;
        private ProviderCallSpec lastSpec;

        private CountingTransport(byte[] outputUtf8) {
            this(new ProviderTransportResult(
                    outputUtf8, ProviderResponseMetadata.unavailable(1L)
            ));
        }

        private CountingTransport(ProviderTransportResult result) {
            this.result = result;
        }

        @Override
        public ProviderTransportResult execute(ProviderCallSpec call) {
            calls.incrementAndGet();
            lastSpec = call;
            return result;
        }
    }
}
