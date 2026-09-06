package com.runningcity.report.provider.springai;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.runningcity.report.coaching.config.CoachingWorkerProperties;
import com.runningcity.report.coaching.envelope.DistanceEnvelopeResult;
import com.runningcity.report.coaching.evidence.CoachingEvidenceAvailability;
import com.runningcity.report.coaching.input.RunCoachingInputV1;
import com.runningcity.report.coaching.output.RunCoachingOutputV1;
import com.runningcity.report.coaching.provider.CoachingProviderRequestProjector;
import com.runningcity.report.coaching.provider.CoachingProviderRequestV1;
import com.runningcity.report.provider.gateway.ProviderCallException;
import com.runningcity.report.provider.gateway.ProviderCallSpec;
import com.runningcity.report.provider.gateway.ProviderCoachingGateway;
import com.runningcity.report.provider.gateway.ProviderCoachingResult;
import com.runningcity.report.provider.gateway.ProviderTransport;
import com.runningcity.report.provider.gateway.ProviderTransportResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfSystemProperty(named = "runningcity.openai.v4-gate.enabled", matches = "true")
class SyntheticOpenAiV4GateTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String MODEL = "gpt-5.4-mini-2026-03-17";
    private static final String KEYCHAIN_SERVICE = "RunningCity-PD187-OpenAI";
    private static final String KEYCHAIN_ACCOUNT = "one-shot";
    private static final long COST_RISK_TOKENS_PER_CALL = 4_096L;

    @Test
    void runsApprovedV4Gate() throws Exception {
        disableSensitiveHttpLogging();
        requireExactModel();
        CoachingWorkerProperties timeouts = new CoachingWorkerProperties();
        timeouts.validateWorker();
        String apiKey = readKeyFromMacOsKeychain();
        CappedTransport transport;
        try {
            transport = new CappedTransport(SpringAiSpikeTransport.openAiOneShot(
                    apiKey, MODEL, timeouts.getProviderConnectTimeout(),
                    timeouts.getProviderReadTimeout()
            ));
        } finally {
            apiKey = null;
        }

        Path outputDirectory = requiredPath("PD187_OPENAI_OUTPUT_DIR");
        Path callsPath = outputDirectory.resolve("v4-gate-calls.jsonl");
        SyntheticOpenAiV4GateHarness harness = new SyntheticOpenAiV4GateHarness();
        var result = harness.run(
                plans(),
                (callNumber, concurrency, plan) -> probe(
                        callNumber, concurrency, plan, transport
                ),
                new SyntheticOpenAiV4GateHarness.JsonLinesRecorder(callsPath),
                timeouts.getProviderAttemptDeadline().multipliedBy(2).toMillis()
        );

        ObjectNode summary = SyntheticOpenAiV4GateHarness.summary(result);
        summary.put("schema_version", 1);
        summary.put("dataset", "PD187-OPENAI-V4-STAGED-GATE-V2");
        summary.put("source", "SYNTHETIC_INPUT_ACTUAL_OPENAI");
        summary.put("production_traffic", false);
        summary.put("requested_model", MODEL);
        summary.put("prompt_version", CoachingProviderRequestV1.PROMPT_VERSION_4);
        summary.put("max_provider_calls", SyntheticOpenAiV4GateHarness.MAX_PROVIDER_CALLS);
        summary.put("raw_prompt_retained", false);
        summary.put("raw_response_retained", false);
        summary.put("credential_retained", false);
        summary.put("generated_at", Instant.now().truncatedTo(ChronoUnit.SECONDS).toString());
        summary.put("commit", System.getenv().getOrDefault("PD187_COMMIT", "UNRECORDED"));
        Files.createDirectories(outputDirectory);
        JSON.writerWithDefaultPrettyPrinter().writeValue(
                outputDirectory.resolve("v4-gate-summary.json").toFile(), summary
        );
        writeRepresentatives(result);

        assertEquals(transport.calls(), result.providerCalls());
        assertTrue(result.allStagesPassed(), "V4 live gate stopped; inspect sanitized files");
        assertEquals(SyntheticOpenAiV4GateHarness.MAX_PROVIDER_CALLS, transport.calls());
    }

    private SyntheticOpenAiV4GateHarness.CallObservation probe(
            int callNumber,
            int concurrency,
            SyntheticOpenAiV4GateHarness.CallPlan plan,
            CappedTransport transport
    ) {
        long started = System.nanoTime();
        RunCoachingInputV1 input = (RunCoachingInputV1) plan.payload();
        try {
            var projected = new CoachingProviderRequestProjector().project(input);
            if (!CoachingProviderRequestV1.PROMPT_VERSION_4.equals(projected.promptVersion())) {
                return failure(callNumber, concurrency, plan, started,
                        "PROMPT_VERSION_MISMATCH", null);
            }
            ProviderCoachingResult result = new ProviderCoachingGateway(transport).generate(
                    input, new String(projected.utf8(), StandardCharsets.UTF_8)
            );
            RunCoachingOutputV1 output = result.output().output();
            List<RunCoachingOutputV1.EvidenceRef> available =
                    CoachingEvidenceAvailability.availableFor(input);
            boolean reportEvidence = CoachingEvidenceAvailability.isValidSelection(
                    output.report().evidenceRefs(), available
            );
            boolean reportOnly = "REPORT_ONLY".equals(plan.branch());
            boolean branchValid = reportOnly
                    ? output.resultKind() == RunCoachingOutputV1.ResultKind.REPORT_ONLY
                    && output.proposal() == null
                    : output.resultKind() == RunCoachingOutputV1.ResultKind.PROPOSAL
                    && output.proposal() != null;
            boolean proposalEvidence = reportOnly
                    || CoachingEvidenceAvailability.isValidSelection(
                    output.proposal().evidenceRefs(), available
            );
            boolean targetValid = reportOnly || (
                    output.proposal().targetMetres()
                            >= input.envelope().inclusiveLowerBoundMetres()
                    && output.proposal().targetMetres()
                            <= input.envelope().inclusiveUpperBoundMetres()
                    && output.proposal().targetMetres()
                            % DistanceEnvelopeResult.TARGET_GRID_METRES == 0L
            );
            boolean modelValid = result.metadata().model() == null
                    || MODEL.equals(result.metadata().model());
            boolean costRisk = result.metadata().totalTokens() != null
                    && result.metadata().totalTokens() > COST_RISK_TOKENS_PER_CALL;
            if (available.size() != 4 || !reportEvidence || !proposalEvidence
                    || !branchValid || !targetValid || !modelValid || costRisk) {
                return failure(
                        callNumber, concurrency, plan, started,
                        costRisk ? "COST_RISK" : "LOCAL_POST_VALIDATION", null
                );
            }
            return SyntheticOpenAiV4GateHarness.CallObservation.success(
                    callNumber, concurrency, plan.branch(), available.size(),
                    output.report().evidenceRefs().size(),
                    reportOnly ? null : output.proposal().evidenceRefs().size(),
                    elapsedMillis(started), result.metadata().inputTokens(),
                    result.metadata().outputTokens(), result.metadata().totalTokens(),
                    result.metadata().model(), JSON.writeValueAsString(output)
            );
        } catch (ProviderCallException failure) {
            return failure(
                    callNumber, concurrency, plan, started,
                    failure.failure().code().name(),
                    failure.failure().validationDetailCode() == null ? null
                            : failure.failure().validationDetailCode().name()
            );
        } catch (RuntimeException | IOException failure) {
            return failure(callNumber, concurrency, plan, started, "UNEXPECTED", null);
        }
    }

    private SyntheticOpenAiV4GateHarness.CallObservation failure(
            int callNumber,
            int concurrency,
            SyntheticOpenAiV4GateHarness.CallPlan plan,
            long started,
            String errorCode,
            String validationDetail
    ) {
        return SyntheticOpenAiV4GateHarness.CallObservation.failure(
                callNumber, concurrency, plan.branch(), elapsedMillis(started),
                errorCode, validationDetail
        );
    }

    private void writeRepresentatives(SyntheticOpenAiV4GateHarness.Result result)
            throws IOException {
        ObjectNode node = JSON.createObjectNode();
        for (var call : result.calls()) {
            if (!call.success() || call.representativeBody() == null) continue;
            String field = "REPORT_ONLY".equals(call.branch()) ? "report_only" : "proposal";
            if (!node.has(field)) node.set(field, JSON.readTree(call.representativeBody()));
        }
        JSON.writerWithDefaultPrettyPrinter().writeValue(
                requiredPath("PD187_REPRESENTATIVE_FILE").toFile(), node
        );
    }

    private List<SyntheticOpenAiV4GateHarness.CallPlan> plans() {
        return List.of(
                new SyntheticOpenAiV4GateHarness.CallPlan(
                        "REPORT_ONLY", reportOnlyInput(1)
                ),
                new SyntheticOpenAiV4GateHarness.CallPlan(
                        "REPORT_ONLY", reportOnlyInput(2)
                ),
                new SyntheticOpenAiV4GateHarness.CallPlan(
                        "PROPOSAL", proposalInput(1)
                ),
                new SyntheticOpenAiV4GateHarness.CallPlan(
                        "PROPOSAL", proposalInput(2)
                )
        );
    }

    private RunCoachingInputV1 reportOnlyInput(int variant) {
        return input(
                94_000L + variant, RunCoachingInputV1.DistanceStatus.MISSING,
                "SOURCE_MISSING", null,
                DistanceEnvelopeResult.reportOnly(
                        DistanceEnvelopeResult.NoProposalReason.DISTANCE_MISSING
                ),
                variant == 1 ? "MISSED" : "MET",
                variant == 1 ? "TARGET_NOT_REACHED" : "TARGET_REACHED",
                variant != 1
        );
    }

    private RunCoachingInputV1 proposalInput(int variant) {
        long distance = variant == 1 ? 5_000L : 5_200L;
        return input(
                95_000L + variant, RunCoachingInputV1.DistanceStatus.AVAILABLE,
                "NONE", distance,
                DistanceEnvelopeResult.envelope(
                        DistanceEnvelopeResult.Direction.INCREASE_ALLOWED,
                        distance, distance + 500L
                ),
                variant == 1 ? "MET" : "MISSED",
                variant == 1 ? "TARGET_REACHED" : "TARGET_NOT_REACHED",
                variant == 1
        );
    }

    private RunCoachingInputV1 input(
            long id,
            RunCoachingInputV1.DistanceStatus distanceStatus,
            String distanceReason,
            Long distanceMetres,
            DistanceEnvelopeResult envelope,
            String priorOutcome,
            String priorReason,
            boolean priorSucceeded
    ) {
        return new RunCoachingInputV1(
                RunCoachingInputV1.SCHEMA_VERSION,
                id, id + 100L, id + 200L,
                Instant.parse("2026-09-01T00:00:00Z"), (short) 1,
                "a".repeat(64), id + 300L, "RCV2-DISTANCE-SNAPSHOT-001",
                distanceStatus, distanceReason, distanceMetres,
                "RCV2-COACHING-READINESS-001",
                new RunCoachingInputV1.Reflection(
                        "SUBMITTED", Instant.parse("2026-09-01T00:30:00Z"),
                        1, Instant.parse("2026-09-01T00:30:00Z"), 3, 2
                ),
                new RunCoachingInputV1.Anchor(
                        RunCoachingInputV1.Anchor.State.SELECTED,
                        id + 400L, Instant.parse("2026-08-20T00:00:00Z"), (short) 1,
                        "b".repeat(64), id + 500L,
                        "RCV2-DISTANCE-SNAPSHOT-001", 4_800L
                ),
                envelope,
                new RunCoachingInputV1.PriorEvaluation(
                        RunCoachingInputV1.PriorEvaluation.State.EVALUATED,
                        id + 600L, id + 700L, "RCV2-MISSION-EVALUATOR-001",
                        "RCV2-COACHING-CRITERIA-001", "c".repeat(64),
                        "DISTANCE", "GTE", "METRES", 5_000L,
                        priorOutcome, priorReason, priorSucceeded
                )
        );
    }

    private static Path requiredPath(String environmentName) {
        String value = System.getenv(environmentName);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(environmentName + " is required");
        }
        return Path.of(value);
    }

    private static String readKeyFromMacOsKeychain() throws IOException, InterruptedException {
        Process process = new ProcessBuilder(
                "/usr/bin/security", "find-generic-password", "-w",
                "-s", KEYCHAIN_SERVICE, "-a", KEYCHAIN_ACCOUNT
        ).start();
        if (!process.waitFor(20, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            process.waitFor();
            throw new IllegalStateException("OpenAI comparison Keychain access timed out");
        }
        byte[] secret = process.getInputStream().readAllBytes();
        process.getErrorStream().readAllBytes();
        String value = new String(secret, StandardCharsets.UTF_8).strip();
        Arrays.fill(secret, (byte) 0);
        if (process.exitValue() != 0 || value.isBlank()) {
            throw new IllegalStateException("OpenAI comparison Keychain entry is unavailable");
        }
        return value;
    }

    private static void requireExactModel() {
        if (!MODEL.equals(System.getenv("RUNNINGCITY_OPENAI_MODEL"))) {
            throw new IllegalStateException("exact approved model is required");
        }
    }

    private static void disableSensitiveHttpLogging() {
        for (String name : List.of(
                "org.springframework.web.client", "org.springframework.http", "org.springframework.ai"
        )) {
            org.slf4j.Logger logger = LoggerFactory.getLogger(name);
            if (logger instanceof Logger logback) logback.setLevel(Level.OFF);
        }
    }

    private static long elapsedMillis(long started) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
    }

    private static final class CappedTransport implements ProviderTransport {
        private final ProviderTransport delegate;
        private final AtomicInteger calls = new AtomicInteger();

        private CappedTransport(ProviderTransport delegate) {
            this.delegate = Objects.requireNonNull(delegate, "delegate");
        }

        @Override
        public ProviderTransportResult execute(ProviderCallSpec call) {
            int next = calls.incrementAndGet();
            if (next > SyntheticOpenAiV4GateHarness.MAX_PROVIDER_CALLS) {
                throw new IllegalStateException("provider call hard cap exceeded");
            }
            return delegate.execute(call);
        }

        int calls() {
            return calls.get();
        }
    }
}
