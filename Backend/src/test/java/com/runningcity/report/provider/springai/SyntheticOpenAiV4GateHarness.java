package com.runningcity.report.provider.springai;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

final class SyntheticOpenAiV4GateHarness {
    static final int REQUESTS_PER_STAGE = 4;
    static final int MAX_PROVIDER_CALLS = 12;
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Set<String> UNEXPECTED_CODES = Set.of(
            "UNEXPECTED", "ADAPTER_INTERNAL", "MODEL_MISMATCH",
            "LOCAL_POST_VALIDATION", "PROMPT_VERSION_MISMATCH", "COST_RISK"
    );

    Result run(
            List<CallPlan> plans,
            Probe probe,
            Recorder recorder,
            long stageDeadlineMillis
    ) throws Exception {
        if (plans.size() != REQUESTS_PER_STAGE || stageDeadlineMillis <= 0) {
            throw new IllegalArgumentException("four plans and positive deadline required");
        }
        AtomicInteger sequence = new AtomicInteger();
        List<StageResult> stages = new ArrayList<>();
        for (int concurrency : List.of(1, 2, 4)) {
            StageResult stage = concurrency == 1
                    ? runSequential(concurrency, plans, probe, recorder, sequence)
                    : runConcurrent(
                            concurrency, plans, probe, recorder, sequence,
                            stageDeadlineMillis
                    );
            stages.add(stage);
            if (!stage.passed()) break;
        }
        int completedCalls = stages.stream().mapToInt(stage -> stage.calls().size()).sum();
        return new Result(completedCalls, List.copyOf(stages));
    }

    private StageResult runSequential(
            int concurrency,
            List<CallPlan> plans,
            Probe probe,
            Recorder recorder,
            AtomicInteger sequence
    ) throws Exception {
        long started = System.nanoTime();
        List<CallObservation> calls = new ArrayList<>();
        for (CallPlan plan : plans) {
            int callNumber = sequence.incrementAndGet();
            CallObservation observation = probe.call(callNumber, concurrency, plan);
            recorder.record(observation);
            calls.add(observation);
            if (!observation.success()) break;
        }
        return new StageResult(concurrency, elapsedMillis(started), List.copyOf(calls));
    }

    private StageResult runConcurrent(
            int concurrency,
            List<CallPlan> plans,
            Probe probe,
            Recorder recorder,
            AtomicInteger sequence,
            long stageDeadlineMillis
    ) throws Exception {
        long started = System.nanoTime();
        CountDownLatch ready = new CountDownLatch(concurrency);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<CallObservation>> futures = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(concurrency)) {
            for (CallPlan plan : plans) {
                int callNumber = sequence.incrementAndGet();
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    CallObservation observation = probe.call(callNumber, concurrency, plan);
                    recorder.record(observation);
                    return observation;
                }));
            }
            if (!ready.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException("stage workers did not become ready");
            }
            start.countDown();
            List<CallObservation> calls = new ArrayList<>();
            long deadline = System.nanoTime()
                    + TimeUnit.MILLISECONDS.toNanos(stageDeadlineMillis);
            for (Future<CallObservation> future : futures) {
                long remaining = deadline - System.nanoTime();
                if (remaining <= 0) throw new java.util.concurrent.TimeoutException();
                calls.add(future.get(remaining, TimeUnit.NANOSECONDS));
            }
            return new StageResult(concurrency, elapsedMillis(started), List.copyOf(calls));
        }
    }

    static ObjectNode summary(Result result) {
        ObjectNode node = JSON.createObjectNode();
        node.put("provider_calls", result.providerCalls());
        node.put("retries", 0);
        node.put("all_stages_passed", result.allStagesPassed());
        ArrayNode stages = node.putArray("stages");
        result.stages().forEach(stage -> stages.add(stage.json()));
        return node;
    }

    static ObjectNode sanitized(CallObservation call) {
        ObjectNode node = JSON.createObjectNode();
        node.put("call_number", call.callNumber());
        node.put("provider_concurrency", call.concurrency());
        node.put("branch", call.branch());
        node.put("success", call.success());
        node.put("schema_valid", call.schemaValid());
        node.put("domain_valid", call.domainValid());
        node.put("evidence_valid", call.evidenceValid());
        node.put("branch_valid", call.branchValid());
        node.put("target_valid", call.targetValid());
        node.put("available_evidence_count", call.availableEvidenceCount());
        putNullable(node, "report_evidence_count", call.reportEvidenceCount());
        putNullable(node, "proposal_evidence_count", call.proposalEvidenceCount());
        node.put("latency_millis", call.latencyMillis());
        putNullable(node, "input_tokens", call.inputTokens());
        putNullable(node, "output_tokens", call.outputTokens());
        putNullable(node, "total_tokens", call.totalTokens());
        putNullable(node, "observed_model", call.observedModel());
        putNullable(node, "error_code", call.errorCode());
        putNullable(node, "validation_detail", call.validationDetailCode());
        return node;
    }

    private static void putNullable(ObjectNode node, String field, Object value) {
        if (value == null) node.putNull(field);
        else if (value instanceof Number number) node.put(field, number.longValue());
        else node.put(field, value.toString());
    }

    private static long elapsedMillis(long started) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
    }

    private static long percentile(List<Long> values, double percentile) {
        if (values.isEmpty()) return 0L;
        List<Long> sorted = values.stream().sorted().toList();
        int index = (int) Math.ceil(percentile * sorted.size()) - 1;
        return sorted.get(Math.max(0, Math.min(index, sorted.size() - 1)));
    }

    interface Probe {
        CallObservation call(int callNumber, int concurrency, CallPlan plan) throws Exception;
    }

    interface Recorder {
        void record(CallObservation observation) throws Exception;
    }

    record CallPlan(String branch, Object payload) {
        CallPlan {
            Objects.requireNonNull(branch, "branch");
            Objects.requireNonNull(payload, "payload");
        }
    }

    record CallObservation(
            int callNumber,
            int concurrency,
            String branch,
            boolean success,
            boolean schemaValid,
            boolean domainValid,
            boolean evidenceValid,
            boolean branchValid,
            boolean targetValid,
            int availableEvidenceCount,
            Integer reportEvidenceCount,
            Integer proposalEvidenceCount,
            long latencyMillis,
            Long inputTokens,
            Long outputTokens,
            Long totalTokens,
            String observedModel,
            String errorCode,
            String validationDetailCode,
            String representativeBody
    ) {
        static CallObservation success(
                int callNumber, int concurrency, String branch,
                int availableEvidenceCount, int reportEvidenceCount,
                Integer proposalEvidenceCount, long latencyMillis,
                Long inputTokens, Long outputTokens, Long totalTokens,
                String observedModel,
                String representativeBody
        ) {
            return new CallObservation(
                    callNumber, concurrency, branch, true,
                    true, true, true, true, true,
                    availableEvidenceCount, reportEvidenceCount,
                    proposalEvidenceCount, latencyMillis,
                    inputTokens, outputTokens, totalTokens,
                    observedModel, null, null, representativeBody
            );
        }

        static CallObservation failure(
                int callNumber, int concurrency, String branch,
                long latencyMillis, String errorCode, String validationDetailCode
        ) {
            return new CallObservation(
                    callNumber, concurrency, branch, false,
                    false, false, false, false, false,
                    0, null, null, latencyMillis,
                    null, null, null, null, errorCode, validationDetailCode, null
            );
        }
    }

    record StageResult(int concurrency, long elapsedMillis, List<CallObservation> calls) {
        boolean passed() {
            return calls.size() == REQUESTS_PER_STAGE
                    && calls.stream().allMatch(CallObservation::success);
        }

        ObjectNode json() {
            ObjectNode node = JSON.createObjectNode();
            node.put("provider_concurrency", concurrency);
            node.put("completed_calls", calls.size());
            node.put("successes", calls.stream().filter(CallObservation::success).count());
            node.put("failures", calls.stream().filter(call -> !call.success()).count());
            node.put("elapsed_millis", elapsedMillis);
            List<Long> latency = calls.stream().map(CallObservation::latencyMillis).toList();
            node.put("latency_p50_millis", percentile(latency, 0.50));
            node.put("latency_p95_millis", percentile(latency, 0.95));
            node.put("input_tokens", sumTokens(CallObservation::inputTokens));
            node.put("output_tokens", sumTokens(CallObservation::outputTokens));
            node.put("total_tokens", sumTokens(CallObservation::totalTokens));
            node.put("http_429", errorCount("HTTP_429"));
            node.put("http_5xx", calls.stream().filter(call -> call.errorCode() != null
                    && call.errorCode().matches("HTTP_50[0234]")).count());
            node.put("timeouts", errorCount("TRANSPORT_TIMEOUT"));
            node.put("unexpected", calls.stream().filter(call -> call.errorCode() != null
                    && UNEXPECTED_CODES.contains(call.errorCode())).count());
            Set<String> details = new TreeSet<>();
            calls.stream().map(CallObservation::validationDetailCode)
                    .filter(Objects::nonNull).forEach(details::add);
            ArrayNode validationDetails = node.putArray("validation_details");
            details.forEach(validationDetails::add);
            return node;
        }

        private long sumTokens(java.util.function.Function<CallObservation, Long> getter) {
            return calls.stream().map(getter).filter(Objects::nonNull)
                    .mapToLong(Long::longValue).sum();
        }

        private long errorCount(String errorCode) {
            return calls.stream().filter(call -> errorCode.equals(call.errorCode())).count();
        }
    }

    record Result(int providerCalls, List<StageResult> stages) {
        boolean allStagesPassed() {
            return providerCalls == MAX_PROVIDER_CALLS
                    && stages.size() == 3
                    && stages.stream().allMatch(StageResult::passed);
        }

        List<CallObservation> calls() {
            return stages.stream().flatMap(stage -> stage.calls().stream()).toList();
        }
    }

    static final class JsonLinesRecorder implements Recorder {
        private final Path path;
        private final Set<Integer> recorded = new TreeSet<>();

        JsonLinesRecorder(Path path) {
            this.path = Objects.requireNonNull(path, "path");
        }

        @Override
        public synchronized void record(CallObservation observation) throws IOException {
            if (!recorded.add(observation.callNumber())) return;
            Files.createDirectories(path.getParent());
            String line = JSON.writeValueAsString(sanitized(observation)) + System.lineSeparator();
            Files.writeString(
                    path, line, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND
            );
        }
    }
}
