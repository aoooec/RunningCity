package com.runningcity.report.coaching.output;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.runningcity.report.coaching.envelope.DistanceEnvelopeResult;
import com.runningcity.report.coaching.input.RunCoachingInputV1;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

import static com.runningcity.report.coaching.output.CoachingOutputValidationException.ErrorCode;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoachingOutputContractTest {
    private static final Path FIXTURE = Path.of(
            "..", "docs", "v2", "fixtures", "coaching-output-001.json"
    );
    private final StrictCoachingOutputParser parser = new StrictCoachingOutputParser();
    private final CoachingOutputDomainValidator validator = new CoachingOutputDomainValidator();

    @Test
    void checkedInFixtureAgreesWithStrictParserAndDomainBranches() throws Exception {
        JsonNode fixture = new ObjectMapper().readTree(FIXTURE.toFile());
        JsonNode proposal = fixture.path("valid_cases").get(0).path("output");
        JsonNode reportOnly = fixture.path("valid_cases").get(1).path("output");

        ValidatedCoachingOutputV1 proposalResult = validator.validate(
                envelopeInput(5_000L, 5_500L, true), parse(proposal)
        );
        assertEquals(RunCoachingOutputV1.ResultKind.PROPOSAL, proposalResult.output().resultKind());
        assertEquals(5_000L, proposalResult.output().proposal().targetMetres());
        assertNull(proposalResult.reportOnlyReason());

        ValidatedCoachingOutputV1 reportResult = validator.validate(
                reportOnlyInput(DistanceEnvelopeResult.NoProposalReason.DISTANCE_MISSING),
                parse(reportOnly)
        );
        assertEquals(RunCoachingOutputV1.ResultKind.REPORT_ONLY, reportResult.output().resultKind());
        assertEquals(DistanceEnvelopeResult.NoProposalReason.DISTANCE_MISSING,
                reportResult.reportOnlyReason());
    }

    @Test
    void checkedInInvalidFixtureRoutesEachCaseToItsExpectedValidationLayer() throws Exception {
        JsonNode fixture = new ObjectMapper().readTree(FIXTURE.toFile());
        for (JsonNode invalid : fixture.path("invalid_cases")) {
            ErrorCode expected = ErrorCode.valueOf(invalid.path("expected_error").asText());
            String raw = fixtureRawResponse(invalid);
            String layer = invalid.path("layer").asText();
            if ("STRICT_TRANSPORT_PARSER".equals(layer) || "SCHEMA_SHAPE".equals(layer)) {
                assertParserFailure(raw, expected);
            } else {
                RunCoachingInputV1 input = fixtureInput(invalid.path("input_envelope"));
                assertDomainFailure(input, raw, expected);
            }
        }
    }

    @Test
    void inclusiveLowerAndUpperTargetsAreAccepted() {
        for (long target : List.of(5_000L, 5_500L)) {
            ValidatedCoachingOutputV1 result = validator.validate(
                    envelopeInput(5_000L, 5_500L, true), parse(proposal(target))
            );
            assertEquals(target, result.output().proposal().targetMetres());
        }
    }

    @Test
    void parserFailsClosedForRawResponseAndTaggedUnionMatrix() {
        assertParserFailure(new byte[0], ErrorCode.VALIDATION_RESPONSE_BLANK);
        assertParserFailure(" \n\t ", ErrorCode.VALIDATION_RESPONSE_BLANK);
        assertParserFailure(new byte[StrictCoachingOutputParser.MAX_RESPONSE_BYTES + 1],
                ErrorCode.VALIDATION_RESPONSE_TOO_LARGE);
        assertParserFailure(concat(new byte[]{(byte) 0xef, (byte) 0xbb, (byte) 0xbf},
                reportOnly().getBytes(StandardCharsets.UTF_8)), ErrorCode.VALIDATION_RESPONSE_BOM);
        assertParserFailure(new byte[]{'{', (byte) 0xc3, '}'},
                ErrorCode.VALIDATION_RESPONSE_UTF8);
        assertParserFailure("{", ErrorCode.VALIDATION_RESPONSE_MALFORMED_JSON);
        assertParserFailure(reportOnly() + " {}", ErrorCode.VALIDATION_RESPONSE_TRAILING_TOKEN);
        assertParserFailure("""
                {"output_kind":"RUN_COACHING_RESULT","schema_version":1,"result_kind":"REPORT_ONLY"}
                """, ErrorCode.VALIDATION_RESPONSE_SHAPE);
        assertParserFailure("""
                {"output_kind":"RUN_COACHING_RESULT","schema_version":1,"result_kind":"REPORT_ONLY","report":null}
                """, ErrorCode.VALIDATION_RESPONSE_SHAPE);
        assertParserFailure("""
                {"output_kind":"RUN_COACHING_RESULT","schema_version":1,"result_kind":"REPORT_ONLY","report":"wrong"}
                """, ErrorCode.VALIDATION_RESPONSE_SHAPE);
        assertParserFailure("""
                {"output_kind":"RUN_COACHING_RESULT","schema_version":1,
                "result_kind":"REPORT_ONLY","result_kind":"PROPOSAL",
                "report":{"text":"ok","evidence_refs":["CURRENT_DISTANCE_OUTCOME"]}}
                """, ErrorCode.VALIDATION_RESPONSE_DUPLICATE_KEY);
        assertParserFailure(reportOnly().replace("\"report\":", "\"extra\":true,\"report\":"),
                ErrorCode.VALIDATION_RESPONSE_SHAPE);
        assertParserFailure(reportOnly().replace("\"report\":", "\"proposal\":null,\"report\":"),
                ErrorCode.VALIDATION_RESPONSE_SHAPE);
        assertParserFailure(reportOnly().replace("RUN_COACHING_RESULT", "WRONG_KIND"),
                ErrorCode.VALIDATION_RESPONSE_SHAPE);
        assertParserFailure(reportOnly().replace("\"schema_version\":1", "\"schema_version\":2"),
                ErrorCode.VALIDATION_RESPONSE_SHAPE);
        assertParserFailure(reportOnly().replace("REPORT_ONLY", "UNKNOWN_KIND"),
                ErrorCode.VALIDATION_RESPONSE_SHAPE);
        assertParserFailure("""
                {"output_kind":"RUN_COACHING_RESULT","schema_version":1,"result_kind":"PROPOSAL",
                "report":{"text":"ok","evidence_refs":["CURRENT_DISTANCE_OUTCOME"]},"proposal":[]}
                """, ErrorCode.VALIDATION_RESPONSE_SHAPE);
        assertParserFailure("""
                {"output_kind":"RUN_COACHING_RESULT","schema_version":1,"result_kind":"PROPOSAL",
                "report":{"text":"ok","evidence_refs":["CURRENT_DISTANCE_OUTCOME"]},
                "proposal":{"metric":"DISTANCE","operator":"GTE","unit":"METRES","target_metres":5000,"reason":"one","evidence_refs":["CURRENT_DISTANCE_OUTCOME"]},
                "proposal":{"metric":"DISTANCE","operator":"GTE","unit":"METRES","target_metres":5000,"reason":"two","evidence_refs":["CURRENT_DISTANCE_OUTCOME"]}}
                """, ErrorCode.VALIDATION_RESPONSE_DUPLICATE_KEY);
        assertParserFailure(proposal(5_000L).replace("\"target_metres\":5000", "\"target_metres\":\"5000\""),
                ErrorCode.VALIDATION_RESPONSE_SHAPE);
        assertParserFailure(proposal(5_000L).replace("\"target_metres\":5000", "\"target_metres\":5000.0"),
                ErrorCode.VALIDATION_RESPONSE_SHAPE);
        assertParserFailure(proposal(5_000L).replace("\"target_metres\":5000", "\"target_metres\":5e3"),
                ErrorCode.VALIDATION_RESPONSE_SHAPE);
        assertParserFailure(proposal(5_000L).replace("\"target_metres\":5000",
                "\"target_metres\":9223372036854775808"), ErrorCode.VALIDATION_RESPONSE_SHAPE);
        assertParserFailure(reportOnly().replace("CURRENT_DISTANCE_OUTCOME", "UNKNOWN"),
                ErrorCode.VALIDATION_RESPONSE_SHAPE);
    }

    @Test
    void domainFailsClosedForBranchEvidenceTargetAndTextMatrix() {
        RunCoachingInputV1 envelope = envelopeInput(5_000L, 5_500L, false);
        assertDomainFailure(envelope, reportOnly(), ErrorCode.VALIDATION_OUTPUT_BRANCH);
        assertDomainFailure(reportOnlyInput(DistanceEnvelopeResult.NoProposalReason.DISTANCE_INVALID),
                proposal(5_000L), ErrorCode.VALIDATION_OUTPUT_BRANCH);
        assertDomainFailure(envelope, proposal(4_900L), ErrorCode.VALIDATION_OUTPUT_TARGET_RANGE);
        assertDomainFailure(envelope, proposal(5_600L), ErrorCode.VALIDATION_OUTPUT_TARGET_RANGE);
        assertDomainFailure(envelope, proposal(5_050L), ErrorCode.VALIDATION_OUTPUT_TARGET_GRID);
        assertDomainFailure(envelope, proposal(5_000L).replace("\"metric\":\"DISTANCE\"",
                "\"metric\":\"PACE\""), ErrorCode.VALIDATION_OUTPUT_PROPOSAL_CONSTRAINT);
        assertDomainFailure(envelope, proposal(5_000L).replace("\"operator\":\"GTE\"",
                "\"operator\":\"LTE\""), ErrorCode.VALIDATION_OUTPUT_PROPOSAL_CONSTRAINT);
        assertDomainFailure(envelope, proposal(5_000L).replace("\"unit\":\"METRES\"",
                "\"unit\":\"KILOMETRES\""), ErrorCode.VALIDATION_OUTPUT_PROPOSAL_CONSTRAINT);
        assertDomainFailure(envelope, proposal(5_000L).replace(
                "[\"CURRENT_DISTANCE_OUTCOME\",\"TERMINAL_REFLECTION\"]", "[]"),
                ErrorCode.VALIDATION_OUTPUT_EVIDENCE);
        assertParserFailure(proposal(5_000L).replace(
                "[\"CURRENT_DISTANCE_OUTCOME\",\"TERMINAL_REFLECTION\"]",
                "[\"CURRENT_DISTANCE_OUTCOME\",\"CURRENT_DISTANCE_OUTCOME\"]"),
                ErrorCode.VALIDATION_RESPONSE_SHAPE);
        assertDomainFailure(envelope, proposal(5_000L).replace(
                "[\"CURRENT_DISTANCE_OUTCOME\",\"TERMINAL_REFLECTION\"]",
                "[\"PRIOR_DISTANCE_ANCHOR\"]"), ErrorCode.VALIDATION_OUTPUT_EVIDENCE);
        assertDomainFailure(envelopeInput(5_000L, 5_500L, true), proposal(5_000L).replace(
                "\"reason\":\"range reason\"", "\"reason\":\" \\u0001 \""),
                ErrorCode.VALIDATION_OUTPUT_TEXT);

        String oneHundredSixty = "🙂".repeat(160);
        ValidatedCoachingOutputV1 accepted = validator.validate(
                envelopeInput(5_000L, 5_500L, false), parse(proposal(5_000L).replace(
                        "\"reason\":\"range reason\"", "\"reason\":\"" + oneHundredSixty + "\""
                ))
        );
        assertEquals(oneHundredSixty, accepted.output().proposal().reason());
        assertDomainFailure(envelopeInput(5_000L, 5_500L, false), proposal(5_000L).replace(
                "\"reason\":\"range reason\"", "\"reason\":\"" + "🙂".repeat(161) + "\""
        ), ErrorCode.VALIDATION_OUTPUT_TEXT);
    }

    @Test
    void unicodeBoundaryTrimmingAndRepeatedParsingAreDeterministicAcrossLocaleTimezone() {
        String fourHundred = "🙂".repeat(400);
        String valid = reportOnly().replace("report-only text", "  " + fourHundred + "  ");
        ValidatedCoachingOutputV1 normalized = validator.validate(
                reportOnlyInput(DistanceEnvelopeResult.NoProposalReason.DISTANCE_MISSING), parse(valid)
        );
        assertEquals(fourHundred, normalized.output().report().text());
        assertDomainFailure(reportOnlyInput(DistanceEnvelopeResult.NoProposalReason.DISTANCE_MISSING),
                reportOnly().replace("report-only text", "🙂".repeat(401)),
                ErrorCode.VALIDATION_OUTPUT_TEXT);

        Locale originalLocale = Locale.getDefault();
        TimeZone originalZone = TimeZone.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            TimeZone.setDefault(TimeZone.getTimeZone("Pacific/Auckland"));
            String expected = parser.parse(proposal(5_000L).getBytes(StandardCharsets.UTF_8)).toString();
            for (int iteration = 0; iteration < 100; iteration++) {
                assertEquals(expected, parser.parse(proposal(5_000L)
                        .getBytes(StandardCharsets.UTF_8)).toString());
            }
        } finally {
            Locale.setDefault(originalLocale);
            TimeZone.setDefault(originalZone);
        }
    }

    @Test
    void domainRejectsInternalAndTestingLanguageFromConsumerCopy() {
        RunCoachingInputV1 envelope = envelopeInput(5_000L, 5_500L, false);
        for (String forbidden : List.of(
                "서버가 정한 목표예요",
                "허용 범위 안의 목표예요",
                "하한 목표예요",
                "검증용 문장입니다",
                "결정론적 결과입니다",
                "스키마에 맞는 결과예요",
                "schema valid",
                "evidence ref selected",
                "allowlist matched",
                "server approved",
                "deterministic test output"
        )) {
            assertDomainFailure(envelope, proposal(5_000L).replace(
                    "\"reason\":\"range reason\"", "\"reason\":\"" + forbidden + "\""
            ), ErrorCode.VALIDATION_OUTPUT_TEXT);
        }

        ValidatedCoachingOutputV1 accepted = validator.validate(
                envelope,
                parse(proposal(5_000L).replace(
                        "\"reason\":\"range reason\"",
                        "\"reason\":\"이번 달리기와 최근 기록을 바탕으로 AI가 제안하는 다음 목표예요.\""
                ))
        );
        assertEquals(
                "이번 달리기와 최근 기록을 바탕으로 AI가 제안하는 다음 목표예요.",
                accepted.output().proposal().reason()
        );
    }

    @Test
    void outputContractProductionSourcesStayProviderAndPersistenceFree() throws Exception {
        Path root = Path.of("..");
        String parserSource = Files.readString(root.resolve(
                "Backend/src/main/java/com/runningcity/report/coaching/output/StrictCoachingOutputParser.java"
        ));
        String validatorSource = Files.readString(root.resolve(
                "Backend/src/main/java/com/runningcity/report/coaching/output/CoachingOutputDomainValidator.java"
        ));
        String workerSource = Files.readString(root.resolve(
                "Backend/src/main/java/com/runningcity/report/job/service/AiJobWorker.java"
        ));
        String modelRequestSource = Files.readString(root.resolve(
                "Backend/src/main/java/com/runningcity/report/job/port/AiModelRequest.java"
        ));

        assertFalse(parserSource.contains("OpenAi") || parserSource.contains("RestClient")
                || parserSource.contains("JdbcClient"));
        assertFalse(validatorSource.contains("JdbcClient") || validatorSource.contains("@Transactional"));
        assertTrue(workerSource.contains("\"V1_REPORT_COMPAT\""));
        assertTrue(modelRequestSource.contains("unsupported input kind"));
    }

    private RunCoachingOutputV1 parse(JsonNode output) {
        return parse(output.toString());
    }

    private String fixtureRawResponse(JsonNode fixtureCase) {
        if (fixtureCase.has("raw_response")) {
            return fixtureCase.path("raw_response").asText();
        }
        JsonNode repeat = fixtureCase.path("report_text_repeat");
        return fixtureCase.path("raw_response_template").asText().replace(
                "{{REPORT_TEXT}}",
                repeat.path("character").asText().repeat(repeat.path("count").asInt())
        );
    }

    private RunCoachingInputV1 fixtureInput(JsonNode envelope) {
        boolean anchorSelected = envelope.path("anchor_selected").asBoolean();
        if ("ENVELOPE".equals(envelope.path("decision_kind").asText())) {
            return envelopeInput(
                    envelope.path("inclusive_lower_bound_metres").longValue(),
                    envelope.path("inclusive_upper_bound_metres").longValue(),
                    anchorSelected
            );
        }
        return reportOnlyInput(DistanceEnvelopeResult.NoProposalReason.valueOf(
                envelope.path("no_proposal_reason").asText()
        ));
    }

    private RunCoachingOutputV1 parse(String output) {
        return parser.parse(output.getBytes(StandardCharsets.UTF_8));
    }

    private void assertParserFailure(String raw, ErrorCode expected) {
        assertParserFailure(raw.getBytes(StandardCharsets.UTF_8), expected);
    }

    private void assertParserFailure(byte[] raw, ErrorCode expected) {
        CoachingOutputValidationException failure = assertThrows(
                CoachingOutputValidationException.class, () -> parser.parse(raw)
        );
        assertEquals(expected, failure.errorCode());
        assertEquals(expected.name(), failure.getMessage());
        if (raw.length > 0) {
            assertFalse(failure.getMessage().contains(new String(raw, StandardCharsets.UTF_8)));
        }
    }

    private void assertDomainFailure(RunCoachingInputV1 input, String raw, ErrorCode expected) {
        CoachingOutputValidationException failure = assertThrows(
                CoachingOutputValidationException.class, () -> validator.validate(input, parse(raw))
        );
        assertEquals(expected, failure.errorCode());
        assertEquals(expected.name(), failure.getMessage());
        assertFalse(failure.getMessage().contains(raw));
    }

    private RunCoachingInputV1 envelopeInput(long lower, long upper, boolean anchorSelected) {
        return input(DistanceEnvelopeResult.envelope(
                DistanceEnvelopeResult.Direction.INCREASE_ALLOWED, lower, upper
        ), anchorSelected);
    }

    private RunCoachingInputV1 reportOnlyInput(DistanceEnvelopeResult.NoProposalReason reason) {
        return input(DistanceEnvelopeResult.reportOnly(reason), false);
    }

    private RunCoachingInputV1 input(DistanceEnvelopeResult envelope, boolean anchorSelected) {
        RunCoachingInputV1.Anchor anchor = anchorSelected
                ? new RunCoachingInputV1.Anchor(
                        RunCoachingInputV1.Anchor.State.SELECTED, 9L,
                        Instant.ofEpochSecond(1_700_000_000L), (short) 1, "b".repeat(64),
                        19L, "RCV2-DISTANCE-SNAPSHOT-001", 4_800L
                ) : RunCoachingInputV1.Anchor.notApplicable();
        return new RunCoachingInputV1(
                1L, 2L, 3L, Instant.ofEpochSecond(1_700_100_000L), (short) 1,
                "a".repeat(64), 4L, "RCV2-DISTANCE-SNAPSHOT-001",
                RunCoachingInputV1.DistanceStatus.AVAILABLE, "NONE", 5_000L,
                "RCV2-COACHING-READINESS-001",
                new RunCoachingInputV1.Reflection(
                        "SKIPPED_BY_USER", Instant.ofEpochSecond(1_700_103_600L),
                        null, null, null, null
                ), anchor, envelope
        );
    }

    private String proposal(long target) {
        return """
                {"output_kind":"RUN_COACHING_RESULT","schema_version":1,"result_kind":"PROPOSAL",
                "report":{"text":"report text","evidence_refs":["CURRENT_DISTANCE_OUTCOME","TERMINAL_REFLECTION"]},
                "proposal":{"metric":"DISTANCE","operator":"GTE","unit":"METRES","target_metres":%d,
                "reason":"range reason","evidence_refs":["CURRENT_DISTANCE_OUTCOME","TERMINAL_REFLECTION"]}}
                """.formatted(target).strip();
    }

    private String reportOnly() {
        return """
                {"output_kind":"RUN_COACHING_RESULT","schema_version":1,"result_kind":"REPORT_ONLY",
                "report":{"text":"report-only text","evidence_refs":["CURRENT_DISTANCE_OUTCOME"]}}
                """.strip();
    }

    private byte[] concat(byte[] first, byte[] second) {
        byte[] combined = new byte[first.length + second.length];
        System.arraycopy(first, 0, combined, 0, first.length);
        System.arraycopy(second, 0, combined, first.length, second.length);
        return combined;
    }
}
