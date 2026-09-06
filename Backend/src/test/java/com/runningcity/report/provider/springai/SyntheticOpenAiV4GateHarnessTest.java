package com.runningcity.report.provider.springai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SyntheticOpenAiV4GateHarnessTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    @TempDir
    Path temporaryDirectory;

    @Test
    void fakeSuccessCompletesAllStagesAndNullErrorCodeCannotBreakSummary() throws Exception {
        Path calls = temporaryDirectory.resolve("calls.jsonl");
        var result = harness().run(
                plans(),
                (number, concurrency, plan) -> success(number, concurrency, plan),
                new SyntheticOpenAiV4GateHarness.JsonLinesRecorder(calls),
                5_000L
        );

        assertTrue(result.allStagesPassed());
        assertEquals(12, result.providerCalls());
        List<String> recorded = Files.readAllLines(calls);
        assertEquals(12, recorded.size());
        assertTrue(recorded.stream().noneMatch(line -> line.contains("not-recorded-by-sanitizer")));
        JsonNode summary = assertDoesNotThrow(
                () -> SyntheticOpenAiV4GateHarness.summary(result)
        );
        assertTrue(summary.path("all_stages_passed").asBoolean());
        assertEquals(0, summary.path("stages").get(0).path("unexpected").asInt());
    }

    @Test
    void validationFailureIsIncrementallyRecordedAndBlocksLaterStages() throws Exception {
        Path calls = temporaryDirectory.resolve("validation.jsonl");
        var result = harness().run(
                plans(),
                (number, concurrency, plan) -> number == 2
                        ? SyntheticOpenAiV4GateHarness.CallObservation.failure(
                                number, concurrency, plan.branch(), 2L,
                                "VALIDATION_DOMAIN", "OUTPUT_EVIDENCE"
                        ) : success(number, concurrency, plan),
                new SyntheticOpenAiV4GateHarness.JsonLinesRecorder(calls),
                5_000L
        );

        assertFalse(result.allStagesPassed());
        assertEquals(2, result.providerCalls());
        assertEquals(1, result.stages().size());
        List<String> recorded = Files.readAllLines(calls);
        assertEquals(2, recorded.size());
        assertEquals("OUTPUT_EVIDENCE",
                JSON.readTree(recorded.get(1)).path("validation_detail").asText());
    }

    @Test
    void transportFailureOnFirstCallPreventsEveryRemainingCall() throws Exception {
        Path calls = temporaryDirectory.resolve("transport.jsonl");
        var result = harness().run(
                plans(),
                (number, concurrency, plan) ->
                        SyntheticOpenAiV4GateHarness.CallObservation.failure(
                                number, concurrency, plan.branch(), 3L,
                                "HTTP_503", null
                        ),
                new SyntheticOpenAiV4GateHarness.JsonLinesRecorder(calls),
                5_000L
        );

        assertEquals(1, result.providerCalls());
        assertEquals(1, Files.readAllLines(calls).size());
        JsonNode stage = SyntheticOpenAiV4GateHarness.summary(result)
                .path("stages").get(0);
        assertEquals(1, stage.path("http_5xx").asInt());
        assertEquals(0, stage.path("successes").asInt());
    }

    @Test
    void unexpectedMidStageFailureStopsSequentialGateAfterItsSafeRecord() throws Exception {
        Path calls = temporaryDirectory.resolve("mid-stop.jsonl");
        var result = harness().run(
                plans(),
                (number, concurrency, plan) -> number == 3
                        ? SyntheticOpenAiV4GateHarness.CallObservation.failure(
                                number, concurrency, plan.branch(), 4L,
                                "UNEXPECTED", null
                        ) : success(number, concurrency, plan),
                new SyntheticOpenAiV4GateHarness.JsonLinesRecorder(calls),
                5_000L
        );

        assertEquals(3, result.providerCalls());
        assertEquals(3, Files.readAllLines(calls).size());
        JsonNode stage = SyntheticOpenAiV4GateHarness.summary(result)
                .path("stages").get(0);
        assertEquals(1, stage.path("unexpected").asInt());
        assertEquals(2, stage.path("successes").asInt());
    }

    private SyntheticOpenAiV4GateHarness harness() {
        return new SyntheticOpenAiV4GateHarness();
    }

    private List<SyntheticOpenAiV4GateHarness.CallPlan> plans() {
        return List.of(
                new SyntheticOpenAiV4GateHarness.CallPlan("REPORT_ONLY", "r1"),
                new SyntheticOpenAiV4GateHarness.CallPlan("REPORT_ONLY", "r2"),
                new SyntheticOpenAiV4GateHarness.CallPlan("PROPOSAL", "p1"),
                new SyntheticOpenAiV4GateHarness.CallPlan("PROPOSAL", "p2")
        );
    }

    private SyntheticOpenAiV4GateHarness.CallObservation success(
            int number,
            int concurrency,
            SyntheticOpenAiV4GateHarness.CallPlan plan
    ) {
        return SyntheticOpenAiV4GateHarness.CallObservation.success(
                number, concurrency, plan.branch(), 4, 4,
                "PROPOSAL".equals(plan.branch()) ? 4 : null,
                1L, 10L, 5L, 15L,
                "gpt-5.4-mini-2026-03-17", "not-recorded-by-sanitizer"
        );
    }
}
