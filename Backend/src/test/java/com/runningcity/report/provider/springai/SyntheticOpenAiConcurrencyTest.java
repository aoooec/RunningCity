package com.runningcity.report.provider.springai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.runningcity.report.coaching.config.CoachingWorkerProperties;
import com.runningcity.report.coaching.envelope.DistanceEnvelopeResult;
import com.runningcity.report.coaching.input.RunCoachingInputV1;
import com.runningcity.report.coaching.output.RunCoachingOutputV1;
import com.runningcity.report.coaching.provider.CoachingProviderRequestProjector;
import com.runningcity.report.provider.gateway.ProviderCallException;
import com.runningcity.report.provider.gateway.ProviderCallSpec;
import com.runningcity.report.provider.gateway.ProviderCoachingGateway;
import com.runningcity.report.provider.gateway.ProviderCoachingResult;
import com.runningcity.report.provider.gateway.ProviderTransport;
import com.runningcity.report.provider.gateway.ProviderTransportResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfSystemProperty(
        named = "runningcity.openai.concurrency.enabled",
        matches = "true"
)
class SyntheticOpenAiConcurrencyTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String KEYCHAIN_SERVICE = "RunningCity-PD187-OpenAI";
    private static final String KEYCHAIN_ACCOUNT = "one-shot";
    private static final int REQUESTS_PER_STAGE = 4;
    private static final int MAX_PROVIDER_CALLS = 12;

    @Test
    void comparesOneTwoAndFourWithTwelveCallHardCap() throws Exception {
        disableSensitiveHttpLogging();
        CoachingWorkerProperties timeouts = new CoachingWorkerProperties();
        timeouts.validateWorker();
        String model = requireModel();
        String apiKey = readKeyFromMacOsKeychain();
        CappedProviderTransport transport;
        try {
            transport = new CappedProviderTransport(
                    SpringAiSpikeTransport.openAiOneShot(
                            apiKey, model, timeouts.getProviderConnectTimeout(),
                            timeouts.getProviderReadTimeout()
                    ),
                    MAX_PROVIDER_CALLS
            );
        } finally {
            apiKey = null;
        }
        RunCoachingInputV1 input = syntheticInput();
        var projected = new CoachingProviderRequestProjector().project(input);
        String prompt = new String(projected.utf8(), StandardCharsets.UTF_8);
        ProviderCoachingGateway gateway = new ProviderCoachingGateway(transport);
        ArrayNode stages = JSON.createArrayNode();
        boolean allPassed = true;

        for (int concurrency : List.of(1, 2, 4)) {
            StageResult stage = runStage(concurrency, gateway, input, prompt, timeouts);
            stages.add(stage.json());
            if (stage.failures() > 0) {
                allPassed = false;
                break;
            }
        }

        ObjectNode result = JSON.createObjectNode();
        result.put("schema_version", 1);
        result.put("dataset", "PD187-OPENAI-CONCURRENCY-COMPARISON-V1");
        result.put("classification", "SMALL_SAMPLE_PLANNING_DIAGNOSTIC");
        result.put("source", "SYNTHETIC_INPUT_ACTUAL_OPENAI");
        result.put("production_traffic", false);
        result.put("requested_model", model);
        result.put("request_schema_version", projected.schemaVersion());
        result.put("prompt_version", projected.promptVersion());
        result.put("requests_per_stage", REQUESTS_PER_STAGE);
        result.put("max_provider_calls", MAX_PROVIDER_CALLS);
        result.put("provider_calls", transport.calls());
        result.put("retry_amplification", transport.calls()
                - stages.size() * REQUESTS_PER_STAGE);
        result.put("raw_prompt_retained", false);
        result.put("raw_response_retained", false);
        result.put("credential_retained", false);
        result.put("generated_at", Instant.now().truncatedTo(ChronoUnit.SECONDS).toString());
        result.put("commit", System.getenv().getOrDefault(
                "PD187_COMMIT", "UNRECORDED"
        ));
        result.set("stages", stages);
        writeResult(result);

        assertTrue(allPassed, "actual OpenAI stage failed; later stages were not run");
        assertEquals(MAX_PROVIDER_CALLS, transport.calls());
    }

    private static void disableSensitiveHttpLogging() {
        for (String name : List.of(
                "org.springframework.web.client",
                "org.springframework.http",
                "org.springframework.ai"
        )) {
            org.slf4j.Logger logger = LoggerFactory.getLogger(name);
            if (logger instanceof Logger logback) {
                logback.setLevel(Level.OFF);
            }
        }
    }

    private StageResult runStage(
            int concurrency,
            ProviderCoachingGateway gateway,
            RunCoachingInputV1 input,
            String prompt,
            CoachingWorkerProperties timeouts
    ) throws Exception {
        CountDownLatch ready = new CountDownLatch(concurrency);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<CallResult>> futures = new ArrayList<>();
        long stageStarted = System.nanoTime();
        try (ExecutorService executor = Executors.newFixedThreadPool(concurrency)) {
            for (int index = 0; index < REQUESTS_PER_STAGE; index++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    long started = System.nanoTime();
                    try {
                        ProviderCoachingResult result = gateway.generate(input, prompt);
                        RunCoachingOutputV1 output = result.output().output();
                        boolean domainValid = output.resultKind()
                                == RunCoachingOutputV1.ResultKind.PROPOSAL
                                && output.proposal() != null
                                && output.proposal().targetMetres() >= 5_000L
                                && output.proposal().targetMetres() <= 5_500L;
                        return CallResult.success(
                                elapsedMillis(started), result.metadata().model(),
                                result.metadata().inputTokens(),
                                result.metadata().outputTokens(),
                                result.metadata().totalTokens(), domainValid
                        );
                    } catch (ProviderCallException failure) {
                        return CallResult.failure(
                                elapsedMillis(started), failure.failure().code().name(),
                                failure.failure().validationDetailCode() == null
                                        ? null
                                        : failure.failure().validationDetailCode().name()
                        );
                    } catch (RuntimeException failure) {
                        return CallResult.failure(
                                elapsedMillis(started), "ADAPTER_INTERNAL", null
                        );
                    }
                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            List<CallResult> results = new ArrayList<>();
            for (Future<CallResult> future : futures) {
                results.add(future.get(
                        timeouts.getProviderAttemptDeadline().toMillis(),
                        TimeUnit.MILLISECONDS
                ));
            }
            return StageResult.from(
                    concurrency, elapsedMillis(stageStarted), results
            );
        }
    }

    private static void writeResult(ObjectNode result) throws IOException {
        String output = System.getenv("PD187_OPENAI_OUTPUT_DIR");
        if (output == null || output.isBlank()) {
            throw new IllegalStateException("PD187_OPENAI_OUTPUT_DIR is required");
        }
        Path directory = Path.of(output);
        Files.createDirectories(directory);
        JSON.writerWithDefaultPrettyPrinter().writeValue(
                directory.resolve("openai-concurrency.json").toFile(), result
        );
    }

    private static long elapsedMillis(long started) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
    }

    private static ObjectNode latencyJson(List<Long> values) {
        List<Long> sorted = values.stream().sorted().toList();
        ObjectNode result = JSON.createObjectNode();
        result.put("count", sorted.size());
        result.put("p50", percentile(sorted, 0.50));
        result.put("p95", percentile(sorted, 0.95));
        result.put("max", sorted.isEmpty() ? 0 : sorted.getLast());
        return result;
    }

    private static long percentile(List<Long> values, double percentile) {
        if (values.isEmpty()) return 0L;
        int index = (int) Math.ceil(percentile * values.size()) - 1;
        return values.get(Math.max(0, Math.min(index, values.size() - 1)));
    }

    private static long sumTokens(List<CallResult> results, TokenKind kind) {
        return results.stream().map(kind::value).filter(java.util.Objects::nonNull)
                .mapToLong(Long::longValue).sum();
    }

    private String requireModel() {
        String model = System.getenv("RUNNINGCITY_OPENAI_MODEL");
        if (model == null || model.isBlank()) {
            throw new IllegalStateException("OpenAI comparison model is not configured");
        }
        return model.strip();
    }

    private String readKeyFromMacOsKeychain() throws IOException, InterruptedException {
        Process process = new ProcessBuilder(
                "/usr/bin/security", "find-generic-password", "-w",
                "-s", KEYCHAIN_SERVICE, "-a", KEYCHAIN_ACCOUNT
        ).start();
        byte[] secret = process.getInputStream().readAllBytes();
        process.getErrorStream().readAllBytes();
        int exit = process.waitFor();
        String value = new String(secret, StandardCharsets.UTF_8).strip();
        Arrays.fill(secret, (byte) 0);
        if (exit != 0 || value.isBlank()) {
            throw new IllegalStateException("OpenAI comparison Keychain entry is unavailable");
        }
        return value;
    }

    private RunCoachingInputV1 syntheticInput() {
        return new RunCoachingInputV1(
                RunCoachingInputV1.SCHEMA_VERSION,
                91_001L, 91_002L, 91_003L,
                Instant.parse("2026-09-01T00:00:00Z"), (short) 1,
                "a".repeat(64), 91_004L, "RCV2-DISTANCE-SNAPSHOT-001",
                RunCoachingInputV1.DistanceStatus.AVAILABLE, "NONE", 5_000L,
                "RCV2-COACHING-READINESS-001",
                new RunCoachingInputV1.Reflection(
                        "SUBMITTED", Instant.parse("2026-09-01T00:30:00Z"),
                        1, Instant.parse("2026-09-01T00:30:00Z"), 3, 2
                ),
                new RunCoachingInputV1.Anchor(
                        RunCoachingInputV1.Anchor.State.SELECTED,
                        90_001L, Instant.parse("2026-08-20T00:00:00Z"), (short) 1,
                        "b".repeat(64), 90_002L,
                        "RCV2-DISTANCE-SNAPSHOT-001", 4_800L
                ),
                DistanceEnvelopeResult.envelope(
                        DistanceEnvelopeResult.Direction.INCREASE_ALLOWED,
                        5_000L, 5_500L
                ),
                new RunCoachingInputV1.PriorEvaluation(
                        RunCoachingInputV1.PriorEvaluation.State.EVALUATED,
                        90_003L, 90_004L, "RCV2-MISSION-EVALUATOR-001",
                        "RCV2-COACHING-CRITERIA-001", "c".repeat(64),
                        "DISTANCE", "GTE", "METRES", 5_000L,
                        "MET", "TARGET_REACHED", true
                )
        );
    }

    private enum TokenKind {
        INPUT {
            @Override Long value(CallResult result) { return result.inputTokens(); }
        },
        OUTPUT {
            @Override Long value(CallResult result) { return result.outputTokens(); }
        },
        TOTAL {
            @Override Long value(CallResult result) { return result.totalTokens(); }
        };

        abstract Long value(CallResult result);
    }

    private record CallResult(
            boolean success,
            long latencyMillis,
            String model,
            Long inputTokens,
            Long outputTokens,
            Long totalTokens,
            boolean domainValid,
            String errorCode,
            String validationDetailCode
    ) {
        static CallResult success(
                long latencyMillis,
                String model,
                Long inputTokens,
                Long outputTokens,
                Long totalTokens,
                boolean domainValid
        ) {
            return new CallResult(
                    true, latencyMillis, model, inputTokens, outputTokens,
                    totalTokens, domainValid, null, null
            );
        }

        static CallResult failure(
                long latencyMillis,
                String errorCode,
                String validationDetailCode
        ) {
            return new CallResult(
                false, latencyMillis, null, null, null, null,
                    false, errorCode, validationDetailCode
            );
        }
    }

    private record StageResult(
            int concurrency,
            int successes,
            int failures,
            int domainValid,
            long elapsedMillis,
            List<CallResult> calls
    ) {
        static StageResult from(
                int concurrency,
                long elapsedMillis,
                List<CallResult> calls
        ) {
            int successes = (int) calls.stream().filter(CallResult::success).count();
            int domainValid = (int) calls.stream().filter(CallResult::domainValid).count();
            return new StageResult(
                    concurrency, successes, calls.size() - successes,
                    domainValid, elapsedMillis, List.copyOf(calls)
            );
        }

        ObjectNode json() {
            ObjectNode result = JSON.createObjectNode();
            result.put("provider_concurrency", concurrency);
            result.put("requests", calls.size());
            result.put("successes", successes);
            result.put("failures", failures);
            result.put("schema_valid", successes);
            result.put("domain_valid", domainValid);
            result.put("elapsed_millis", elapsedMillis);
            result.put("throughput_requests_per_second",
                    elapsedMillis == 0 ? 0.0 : successes * 1_000.0 / elapsedMillis);
            result.set("latency_millis", latencyJson(
                    calls.stream().map(CallResult::latencyMillis).toList()
            ));
            result.put("input_tokens", sumTokens(calls, TokenKind.INPUT));
            result.put("output_tokens", sumTokens(calls, TokenKind.OUTPUT));
            result.put("total_tokens", sumTokens(calls, TokenKind.TOTAL));
            result.put("retry_amplification", 0);
            result.put("http_429", errorCount("HTTP_429"));
            result.put("http_5xx", calls.stream().filter(call -> call.errorCode() != null
                    && call.errorCode().matches("HTTP_50[0234]")).count());
            result.put("timeouts", errorCount("TRANSPORT_TIMEOUT"));
            Set<String> models = new TreeSet<>();
            calls.stream().map(CallResult::model).filter(java.util.Objects::nonNull)
                    .forEach(models::add);
            ArrayNode observedModels = JSON.createArrayNode();
            models.forEach(observedModels::add);
            result.set("observed_response_models", observedModels);
            ObjectNode errors = JSON.createObjectNode();
            calls.stream().map(CallResult::errorCode)
                    .filter(java.util.Objects::nonNull).distinct().sorted()
                    .forEach(code -> errors.put(code, errorCount(code)));
            result.set("stable_errors", errors);
            ObjectNode details = JSON.createObjectNode();
            calls.stream().map(CallResult::validationDetailCode)
                    .filter(java.util.Objects::nonNull).distinct().sorted()
                    .forEach(code -> details.put(code, validationDetailCount(code)));
            result.set("stable_validation_details", details);
            return result;
        }

        private long errorCount(String code) {
            return calls.stream().filter(call -> code.equals(call.errorCode())).count();
        }

        private long validationDetailCount(String code) {
            return calls.stream().filter(
                    call -> code.equals(call.validationDetailCode())
            ).count();
        }
    }

    private static final class CappedProviderTransport implements ProviderTransport {
        private final ProviderTransport delegate;
        private final int maximumCalls;
        private final AtomicInteger calls = new AtomicInteger();

        private CappedProviderTransport(ProviderTransport delegate, int maximumCalls) {
            this.delegate = delegate;
            this.maximumCalls = maximumCalls;
        }

        @Override
        public ProviderTransportResult execute(ProviderCallSpec call) {
            int current = calls.incrementAndGet();
            if (current > maximumCalls) {
                calls.decrementAndGet();
                throw new IllegalStateException("OpenAI comparison call budget exhausted");
            }
            return delegate.execute(call);
        }

        int calls() {
            return calls.get();
        }
    }
}
