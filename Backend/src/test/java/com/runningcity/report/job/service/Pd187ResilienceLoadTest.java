package com.runningcity.report.job.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.runningcity.report.coaching.activation.CoachingSessionLaneRepository;
import com.runningcity.report.coaching.activation.CoachingSessionLaneService;
import com.runningcity.report.coaching.config.CoachingWorkerProperties;
import com.runningcity.report.coaching.envelope.DistanceEnvelopeResult;
import com.runningcity.report.coaching.input.CoachingInputFreezer;
import com.runningcity.report.coaching.input.CoachingInputRepository;
import com.runningcity.report.coaching.output.RunCoachingOutputV1;
import com.runningcity.report.coaching.output.ValidatedCoachingOutputV1;
import com.runningcity.report.coaching.readiness.CoachingReadinessActivator;
import com.runningcity.report.coaching.readiness.CoachingReadinessReconciler;
import com.runningcity.report.coaching.readiness.CoachingReadinessRepository;
import com.runningcity.report.job.port.AiModelFailure;
import com.runningcity.report.job.port.AiModelPort;
import com.runningcity.report.job.port.AiModelRequest;
import com.runningcity.report.job.port.AiModelResult;
import com.runningcity.report.job.port.AiProviderRequestAudit;
import com.runningcity.report.job.repository.AiGenerationJobClaimRepository;
import com.runningcity.report.provider.gateway.ProviderCoachingResult;
import com.runningcity.report.provider.gateway.ProviderResponseMetadata;
import com.runningcity.run.analysis.distance.DistanceSnapshotMaterializer;
import com.runningcity.run.analysis.distance.DistanceSnapshotRepository;
import com.runningcity.run.dto.FinishRequest;
import com.runningcity.run.ownership.JdbcOwnedFinalizedRunAccess;
import com.runningcity.run.reflection.repository.JdbcRunReflectionRepository;
import com.runningcity.run.reflection.service.ReflectionWaitStarter;
import com.runningcity.run.reflection.service.RunReflectionService;
import com.runningcity.run.repository.RunNativeRepository;
import com.runningcity.run.service.RunService;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfEnvironmentVariable(named = "PD187_LOAD_ENABLED", matches = "true")
class Pd187ResilienceLoadTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Duration SCALED_BACKOFF_ONE = Duration.ofMillis(300);
    private static final Duration SCALED_BACKOFF_TWO = Duration.ofMillis(1_200);
    private static final Duration SCALED_POLL = Duration.ofMillis(300);
    private static final String RESULT_TEXT = "합성 거리 미측정 러닝 요약";

    @Test
    void controlledProviderLatencyDegradationBeforeOrAfter() throws Exception {
        TimingProfile timing = TimingProfile.fromEnvironment();
        ArrayNode repetitions = JSON.createArrayNode();
        for (int repetition = 0; repetition < 4; repetition++) {
            try (Fixture fixture = fixture()) {
                String tag = timing.name().toLowerCase() + "-provider-r" + repetition;
                List<Scenario> scenarios = providerProfile(40);
                JobBatch batch = fixture.createReadyJobs(tag, scenarios);
                try (DeterministicFakePort fake = new DeterministicFakePort(
                        batch.scenarioBySha(), 1_000
                )) {
                    BatchStats stats = runWorkers(
                            fixture, batch, fake, timing, 1, Duration.ZERO,
                            Duration.ofSeconds(40)
                    );
                    fake.awaitRemoteCompletions(Duration.ofSeconds(3));
                    assertProviderProfile(timing, stats, fake, batch);
                    if (repetition > 0) {
                        repetitions.add(stats.json(fake));
                    }
                }
            }
        }
        ObjectNode result = baseResult(
                "PD187-PROVIDER-DEGRADATION-V1", timing.name()
        );
        result.put("classification", "CONTROLLED_PROVIDER_LATENCY_DEGRADATION_SIMULATION");
        result.put("time_scale", "1:100");
        result.set("repetitions", repetitions);
        writeResult("provider-" + timing.name().toLowerCase(), result);
    }

    @Test
    void applicationBurstSeparatesFinishAdmissionAndQueueing() throws Exception {
        requireImproved();
        TimingProfile timing = TimingProfile.IMPROVED;
        try (Fixture fixture = fixture()) {
            String tag = "improved-app-burst";
            List<PendingRun> runs = fixture.createPendingRuns(tag, 60);
            List<Long> finishMillis = runInWaves(runs, 5, Duration.ofSeconds(1), run -> {
                long started = System.nanoTime();
                fixture.finishAndPrepareDistance(run);
                return elapsedMillis(started);
            });
            List<Long> admissionMillis = runInWaves(runs, 5, Duration.ZERO, run -> {
                long started = System.nanoTime();
                fixture.skipAndAdmit(run);
                return elapsedMillis(started);
            });
            JobBatch batch = fixture.jobsForTag(tag, constantProfile(60, 25));
            try (DeterministicFakePort fake = new DeterministicFakePort(
                    batch.scenarioBySha(), 1_000
            )) {
                BatchStats stats = runWorkers(
                        fixture, batch, fake, timing, 1, SCALED_POLL,
                        Duration.ofSeconds(30)
                );
                assertEquals(60, stats.terminal());
                assertEquals(60, stats.succeeded());
                assertEquals(60, stats.providerCalls());
                assertEquals(60, stats.results());
                assertEquals(0, stats.failedFinal());
                assertEquals(0, stats.orphanProcessing());

                ObjectNode result = baseResult("PD187-APP-BURST-V1", "IMPROVED");
                result.put("synthetic_users", 60);
                result.put("waves", 12);
                result.put("concurrency_per_wave", 5);
                result.put("wave_interval_millis", 1_000);
                result.put("provider_delay_millis", 25);
                result.put("poll_interval_millis", 300);
                result.put("time_scale", "1:100 for provider and poll");
                result.set("finish_latency_millis", latencyJson(finishMillis));
                result.set("admission_latency_millis", latencyJson(admissionMillis));
                result.set("job_metrics", stats.json(fake));
                result.set("runtime", fixture.runtimeJson());
                writeResult("application-burst", result);
            }
        }
    }

    @Test
    void readinessDueBurstMeasuresPriorityAndOneRowProgress() throws Exception {
        requireImproved();
        try (Fixture fixture = fixture()) {
            fixture.createDueReadinessRuns("readiness-due", 60);
            int timedOut = 0;
            int activated = 0;
            int firstActivationInvocation = -1;
            int invocations = 0;
            while (activated < 60 && invocations < 140) {
                invocations++;
                CoachingReadinessReconciler.ReconciliationOutcome outcome =
                        fixture.readinessReconciler().reconcileOne();
                if (outcome == CoachingReadinessReconciler.ReconciliationOutcome.REFLECTION_TIMED_OUT) {
                    timedOut++;
                }
                if (outcome == CoachingReadinessReconciler.ReconciliationOutcome.SOURCE_SET_ACTIVATED) {
                    activated++;
                    if (firstActivationInvocation < 0) {
                        firstActivationInvocation = invocations;
                    }
                }
            }
            assertEquals(60, timedOut);
            assertEquals(60, activated);
            assertEquals(61, firstActivationInvocation);
            assertEquals(120, invocations);

            ObjectNode result = baseResult("PD187-READINESS-DUE-V1", "IMPROVED");
            result.put("due_sessions", 60);
            result.put("timed_out_transitions", timedOut);
            result.put("source_set_activations", activated);
            result.put("first_activation_invocation", firstActivationInvocation);
            result.put("total_invocations", invocations);
            result.put("default_poll_interval_seconds", 30);
            result.put("projected_first_activation_minutes", 30.5);
            result.put("projected_all_activated_minutes", 60.0);
            result.put("projection_kind", "CODE_DERIVED_NOT_WALL_CLOCK_LOAD_RESULT");
            writeResult("readiness-due", result);
        }
    }

    @Test
    void defaultPollSentinelConfirmsFixedDelayMeaning() throws Exception {
        requireImproved();
        try (Fixture fixture = fixture()) {
            JobBatch batch = fixture.createReadyJobs(
                    "default-poll-sentinel", constantProfile(3, 25)
            );
            long started = System.nanoTime();
            try (DeterministicFakePort fake = new DeterministicFakePort(
                    batch.scenarioBySha(), 1_000
            )) {
                BatchStats stats = runWorkers(
                        fixture, batch, fake, TimingProfile.IMPROVED, 1,
                        Duration.ofSeconds(30), Duration.ofSeconds(75)
                );
                long elapsed = elapsedMillis(started);
                assertEquals(3, stats.succeeded());
                assertTrue(elapsed >= 60_000, "three fixed-delay polls must include two delays");
                ObjectNode result = baseResult("PD187-DEFAULT-POLL-SENTINEL-V1", "IMPROVED");
                result.put("jobs", 3);
                result.put("poll_interval_millis", 30_000);
                result.put("elapsed_millis", elapsed);
                result.set("job_metrics", stats.json(fake));
                writeResult("default-poll-sentinel", result);
            }
        }
    }

    @Test
    void combinedBurstAndCapacityRemainSeparateFromRateLimit() throws Exception {
        requireImproved();
        try (Fixture fixture = fixture()) {
            List<Scenario> combined = combinedProfile(60);
            JobBatch singleBatch = fixture.createReadyJobs("combined-single", combined);
            BatchStats single;
            ObjectNode singleFake;
            try (DeterministicFakePort fake = new DeterministicFakePort(
                    singleBatch.scenarioBySha(), 1
            )) {
                single = runWorkers(
                        fixture, singleBatch, fake, TimingProfile.IMPROVED,
                        1, SCALED_POLL, Duration.ofSeconds(55)
                );
                fake.awaitRemoteCompletions(Duration.ofSeconds(3));
                singleFake = fake.json();
            }

            JobBatch scaleOutBatch = fixture.createReadyJobs("combined-two", combined);
            BatchStats scaleOut;
            ObjectNode scaleOutFake;
            try (DeterministicFakePort fake = new DeterministicFakePort(
                    scaleOutBatch.scenarioBySha(), 1
            )) {
                scaleOut = runWorkers(
                        fixture, scaleOutBatch, fake, TimingProfile.IMPROVED,
                        2, SCALED_POLL, Duration.ofSeconds(55)
                );
                fake.awaitRemoteCompletions(Duration.ofSeconds(3));
                scaleOutFake = fake.json();
            }

            assertEquals(60, single.terminal());
            assertEquals(60, scaleOut.terminal());
            assertEquals(0, single.orphanProcessing());
            assertEquals(0, scaleOut.orphanProcessing());
            assertTrue(single.providerCalls() <= 180);
            assertTrue(scaleOut.providerCalls() <= 180);

            ObjectNode result = baseResult("PD187-COMBINED-V1", "IMPROVED");
            result.put("jobs_per_run", 60);
            result.put("fake_provider_capacity", 1);
            result.set("single_worker", single.json(singleFake));
            result.set("two_workers_unique_ids", scaleOut.json(scaleOutFake));
            writeResult("combined", result);
        }
    }

    @Test
    void rateLimitProfileMeasuresFixedBackoffAmplification() throws Exception {
        requireImproved();
        try (Fixture fixture = fixture()) {
            List<Scenario> scenarios = constantProfile(40, 25);
            for (int index = 0; index < 10; index++) {
                scenarios.set(index, scenarios.get(index).withRateLimitFirstAttempt());
            }
            JobBatch batch = fixture.createReadyJobs("rate-limit", scenarios);
            try (DeterministicFakePort fake = new DeterministicFakePort(
                    batch.scenarioBySha(), 2
            )) {
                BatchStats stats = runWorkers(
                        fixture, batch, fake, TimingProfile.IMPROVED,
                        2, Duration.ZERO, Duration.ofSeconds(20)
                );
                assertEquals(40, stats.succeeded());
                assertEquals(50, stats.providerCalls());
                assertEquals(50, fake.calls());
                assertEquals(10, stats.retryableAttemptOutcomes());

                ObjectNode result = baseResult("PD187-429-V1", "IMPROVED");
                result.put("jobs", 40);
                result.put("first_attempt_429_jobs", 10);
                result.put("retry_after_seconds_observed_by_fake", 5);
                result.put("job_policy_backoff_millis", 300);
                result.put("expected_provider_calls", 50);
                result.set("job_metrics", stats.json(fake));
                writeResult("rate-limit", result);
            }
        }
    }

    private Fixture fixture() {
        String url = System.getenv("AI_RECOVERY_DB_URL");
        Assumptions.assumeTrue(url != null, "run through tools/pd187_resilience_load.py");
        return new Fixture(
                url,
                System.getenv("AI_RECOVERY_DB_USER"),
                System.getenv("AI_RECOVERY_DB_PASSWORD")
        );
    }

    private void requireImproved() {
        Assumptions.assumeTrue(
                TimingProfile.fromEnvironment() == TimingProfile.IMPROVED,
                "application and combined diagnostics run once on improved"
        );
    }

    private static List<Scenario> providerProfile(int expected) {
        List<Scenario> values = new ArrayList<>();
        add(values, 24, new Scenario(25, true, false));
        add(values, 10, new Scenario(110, true, false));
        add(values, 4, new Scenario(850, true, false));
        add(values, 2, new Scenario(1_100, false, false));
        assertEquals(expected, values.size());
        return values;
    }

    private static List<Scenario> combinedProfile(int expected) {
        List<Scenario> values = new ArrayList<>();
        add(values, 36, new Scenario(25, true, false));
        add(values, 15, new Scenario(110, true, false));
        add(values, 6, new Scenario(850, true, false));
        add(values, 3, new Scenario(1_100, false, false));
        assertEquals(expected, values.size());
        return values;
    }

    private static List<Scenario> constantProfile(int count, long delayMillis) {
        List<Scenario> values = new ArrayList<>();
        add(values, count, new Scenario(delayMillis, true, false));
        return values;
    }

    private static void add(List<Scenario> target, int count, Scenario scenario) {
        for (int index = 0; index < count; index++) {
            target.add(scenario);
        }
    }

    private static void assertProviderProfile(
            TimingProfile timing,
            BatchStats stats,
            DeterministicFakePort fake,
            JobBatch batch
    ) {
        assertEquals(40, stats.terminal());
        assertEquals(0, stats.orphanProcessing());
        assertEquals(stats.providerCalls(), fake.calls());
        assertEquals(0, stats.duplicateAttemptCalls());
        assertEquals(stats.succeeded(), stats.results());
        if (timing == TimingProfile.BASELINE) {
            assertEquals(24, stats.succeeded());
            assertEquals(16, stats.failedFinal());
            assertEquals(72, stats.providerCalls());
            assertEquals(14, observedFalseTimeoutJobs(fixtureStates(stats), fake, batch));
        } else {
            assertEquals(38, stats.succeeded());
            assertEquals(2, stats.failedFinal());
            assertEquals(44, stats.providerCalls());
            assertEquals(0, observedFalseTimeoutJobs(fixtureStates(stats), fake, batch));
        }
    }

    private static Map<String, String> fixtureStates(BatchStats stats) {
        return stats.stateBySha();
    }

    private static int observedFalseTimeoutJobs(
            Map<String, String> stateBySha,
            DeterministicFakePort fake,
            JobBatch batch
    ) {
        int count = 0;
        for (Map.Entry<String, Scenario> entry : batch.scenarioBySha().entrySet()) {
            if (entry.getValue().withinImprovedBudget()
                    && "FAILED_FINAL".equals(stateBySha.get(entry.getKey()))
                    && fake.completedCalls(entry.getKey()) > 0) {
                count++;
            }
        }
        return count;
    }

    private static BatchStats runWorkers(
            Fixture fixture,
            JobBatch batch,
            DeterministicFakePort fake,
            TimingProfile timing,
            int workerCount,
            Duration pollDelay,
            Duration timeout
    ) throws Exception {
        AiJobRecoveryScheduler recovery = new AiJobRecoveryScheduler(fixture.jdbc());
        AtomicBoolean stop = new AtomicBoolean();
        List<ExecutorService> providerExecutors = new ArrayList<>();
        try (ExecutorService workers = Executors.newFixedThreadPool(workerCount)) {
            List<Future<?>> futures = new ArrayList<>();
            for (int index = 0; index < workerCount; index++) {
                ExecutorService providerExecutor = new ThreadPoolExecutor(
                        1, 1, 0L, TimeUnit.MILLISECONDS,
                        new java.util.concurrent.ArrayBlockingQueue<>(1),
                        new ThreadPoolExecutor.AbortPolicy()
                );
                providerExecutors.add(providerExecutor);
                String workerId = "pd187-worker-" + index;
                AiJobWorker worker = new AiJobWorker(
                        workerId,
                        new AiGenerationJobClaimRepository(fixture.jdbc()),
                        new AiJobAttemptService(fixture.jdbc()),
                        new AiJobRetryPolicy(List.of(
                                SCALED_BACKOFF_ONE, SCALED_BACKOFF_TWO
                        )),
                        fake,
                        timing.attemptDeadline(),
                        timing.leaseDuration(),
                        AiJobWorker.ClaimScope.COACHING,
                        Clock.systemUTC(),
                        providerExecutor
                );
                futures.add(workers.submit(() -> {
                    while (!stop.get()) {
                        recovery.releaseDueCoachingRetries(Instant.now());
                        AiJobWorker.RunOutcome outcome = worker.runOne();
                        if (outcome == AiJobWorker.RunOutcome.NO_JOB) {
                            sleep(Duration.ofMillis(10));
                        } else if (!pollDelay.isZero()) {
                            sleep(pollDelay);
                        }
                    }
                }));
            }

            long deadline = System.nanoTime() + timeout.toNanos();
            while (System.nanoTime() < deadline
                    && fixture.terminalCount(batch.tag()) < batch.size()) {
                sleep(Duration.ofMillis(20));
            }
            stop.set(true);
            for (Future<?> future : futures) {
                future.get(5, TimeUnit.SECONDS);
            }
        } finally {
            for (ExecutorService executor : providerExecutors) {
                executor.shutdownNow();
            }
        }
        BatchStats stats = fixture.stats(batch.tag());
        assertEquals(batch.size(), stats.terminal(), "workload did not drain before timeout");
        return stats;
    }

    private static <T> List<Long> runInWaves(
            List<T> values,
            int waveSize,
            Duration betweenWaves,
            TimedOperation<T> operation
    ) throws Exception {
        List<Long> timings = new ArrayList<>();
        try (ExecutorService executor = Executors.newFixedThreadPool(waveSize)) {
            for (int offset = 0; offset < values.size(); offset += waveSize) {
                int end = Math.min(values.size(), offset + waveSize);
                CountDownLatch ready = new CountDownLatch(end - offset);
                CountDownLatch start = new CountDownLatch(1);
                List<Future<Long>> futures = new ArrayList<>();
                for (T value : values.subList(offset, end)) {
                    futures.add(executor.submit(() -> {
                        ready.countDown();
                        start.await();
                        return operation.run(value);
                    }));
                }
                ready.await(5, TimeUnit.SECONDS);
                start.countDown();
                for (Future<Long> future : futures) {
                    timings.add(future.get(10, TimeUnit.SECONDS));
                }
                if (end < values.size() && !betweenWaves.isZero()) {
                    sleep(betweenWaves);
                }
            }
        }
        return timings;
    }

    private static ObjectNode baseResult(String dataset, String profile) {
        ObjectNode result = JSON.createObjectNode();
        result.put("schema_version", 1);
        result.put("dataset", dataset);
        result.put("profile", profile);
        result.put("source", "SYNTHETIC_LOCAL_ONLY");
        result.put("external_api_calls", 0);
        result.put("actual_openai_load", false);
        result.put("production_traffic", false);
        result.put("commit", System.getenv().getOrDefault("PD187_COMMIT", "UNRECORDED"));
        result.put("java_version", System.getProperty("java.version"));
        result.put("generated_at", Instant.now().truncatedTo(ChronoUnit.SECONDS).toString());
        return result;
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

    private static long percentile(List<Long> sorted, double percentile) {
        if (sorted.isEmpty()) return 0L;
        int index = (int) Math.ceil(percentile * sorted.size()) - 1;
        return sorted.get(Math.max(0, Math.min(index, sorted.size() - 1)));
    }

    private static void writeResult(String name, ObjectNode result) throws IOException {
        String output = System.getenv("PD187_OUTPUT_DIR");
        if (output == null || output.isBlank()) {
            throw new IllegalStateException("PD187_OUTPUT_DIR is required");
        }
        Path directory = Path.of(output);
        Files.createDirectories(directory);
        JSON.writerWithDefaultPrettyPrinter().writeValue(
                directory.resolve(name + ".json").toFile(), result
        );
    }

    private static long elapsedMillis(long startedNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos);
    }

    private static void sleep(Duration duration) {
        try {
            Thread.sleep(duration);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("test driver interrupted", interrupted);
        }
    }

    private enum TimingProfile {
        BASELINE(Duration.ofMillis(100), Duration.ofMillis(300)),
        IMPROVED(Duration.ofMillis(1_000), Duration.ofMillis(1_200));

        private final Duration attemptDeadline;
        private final Duration leaseDuration;

        TimingProfile(Duration attemptDeadline, Duration leaseDuration) {
            this.attemptDeadline = attemptDeadline;
            this.leaseDuration = leaseDuration;
        }

        Duration attemptDeadline() {
            return attemptDeadline;
        }

        Duration leaseDuration() {
            return leaseDuration;
        }

        static TimingProfile fromEnvironment() {
            return valueOf(System.getenv().getOrDefault("PD187_PROFILE", "").toUpperCase());
        }
    }

    private record Scenario(
            long delayMillis,
            boolean withinImprovedBudget,
            boolean rateLimitFirstAttempt
    ) {
        Scenario withRateLimitFirstAttempt() {
            return new Scenario(delayMillis, withinImprovedBudget, true);
        }
    }

    private record PendingRun(long userId, long sessionId, String key) {
    }

    private record ReadyJob(long jobId, String sha, Scenario scenario) {
    }

    private record JobBatch(String tag, List<ReadyJob> jobs) {
        int size() {
            return jobs.size();
        }

        Map<String, Scenario> scenarioBySha() {
            Map<String, Scenario> result = new HashMap<>();
            for (ReadyJob job : jobs) {
                result.put(job.sha(), job.scenario());
            }
            return Map.copyOf(result);
        }
    }

    private record BatchStats(
            int terminal,
            int succeeded,
            int failedFinal,
            int providerCalls,
            int results,
            int retryableAttemptOutcomes,
            int duplicateAttemptCalls,
            int orphanProcessing,
            List<Long> queueWaitMillis,
            List<Long> endToEndMillis,
            Map<String, String> stateBySha
    ) {
        ObjectNode json(DeterministicFakePort fake) {
            return json(fake.json());
        }

        ObjectNode json(ObjectNode fake) {
            ObjectNode result = JSON.createObjectNode();
            result.put("terminal", terminal);
            result.put("succeeded", succeeded);
            result.put("failed_final", failedFinal);
            result.put("provider_calls", providerCalls);
            result.put("results", results);
            result.put("retryable_attempt_outcomes", retryableAttemptOutcomes);
            result.put("duplicate_attempt_calls", duplicateAttemptCalls);
            result.put("orphan_processing", orphanProcessing);
            result.set("queue_wait_millis", latencyJson(queueWaitMillis));
            result.set("end_to_end_millis", latencyJson(endToEndMillis));
            result.set("fake_provider", fake);
            return result;
        }
    }

    @FunctionalInterface
    private interface TimedOperation<T> {
        long run(T value) throws Exception;
    }

    private static final class DeterministicFakePort implements AiModelPort, AutoCloseable {
        private final Map<String, Scenario> scenarios;
        private final Semaphore capacity;
        private final ScheduledExecutorService remote = Executors.newScheduledThreadPool(4);
        private final AtomicInteger calls = new AtomicInteger();
        private final AtomicInteger completed = new AtomicInteger();
        private final AtomicInteger canceledBeforeCapacity = new AtomicInteger();
        private final AtomicInteger active = new AtomicInteger();
        private final AtomicInteger maxActive = new AtomicInteger();
        private final AtomicInteger sameJobOverlap = new AtomicInteger();
        private final Map<String, AtomicInteger> completedBySha = new ConcurrentHashMap<>();
        private final Map<String, AtomicInteger> activeBySha = new ConcurrentHashMap<>();

        private DeterministicFakePort(Map<String, Scenario> scenarios, int capacity) {
            this.scenarios = scenarios;
            this.capacity = new Semaphore(capacity);
        }

        @Override
        public AiModelResult generate(AiModelRequest request, Duration timeout) {
            Scenario scenario = Optional.ofNullable(scenarios.get(request.canonicalSha256()))
                    .orElseThrow(() -> new IllegalArgumentException("unknown synthetic request"));
            calls.incrementAndGet();
            if (scenario.rateLimitFirstAttempt() && request.attemptNo() == 1) {
                throw new AiModelFailure(AiModelFailure.Kind.RATE_LIMIT);
            }

            boolean acquired = false;
            long started = System.nanoTime();
            try {
                capacity.acquire();
                acquired = true;
                int current = active.incrementAndGet();
                maxActive.accumulateAndGet(current, Math::max);
                int sameJob = activeBySha.computeIfAbsent(
                        request.canonicalSha256(), ignored -> new AtomicInteger()
                ).incrementAndGet();
                if (sameJob > 1) sameJobOverlap.incrementAndGet();
                Thread.sleep(scenario.delayMillis());
                complete(request.canonicalSha256());
                release(request.canonicalSha256());
                acquired = false;
                return coachingResult(elapsedMillis(started));
            } catch (InterruptedException interrupted) {
                long elapsed = elapsedMillis(started);
                if (acquired) {
                    long remaining = Math.max(0L, scenario.delayMillis() - elapsed);
                    remote.schedule(() -> {
                        complete(request.canonicalSha256());
                        release(request.canonicalSha256());
                    }, remaining, TimeUnit.MILLISECONDS);
                } else {
                    canceledBeforeCapacity.incrementAndGet();
                }
                throw new AiModelFailure(AiModelFailure.Kind.TIMEOUT);
            }
        }

        @Override
        public Optional<AiProviderRequestAudit> requestAudit(AiModelRequest request) {
            String prompt = request.schemaVersion() == 1
                    ? "RUN_COACHING_PROMPT_V1" : "RUN_COACHING_PROMPT_V2";
            return Optional.of(new AiProviderRequestAudit(
                    Integer.toString(request.schemaVersion()), prompt,
                    request.canonicalSha256()
            ));
        }

        private void complete(String sha) {
            completed.incrementAndGet();
            completedBySha.computeIfAbsent(sha, ignored -> new AtomicInteger())
                    .incrementAndGet();
        }

        private void release(String sha) {
            active.decrementAndGet();
            activeBySha.get(sha).decrementAndGet();
            capacity.release();
        }

        int calls() {
            return calls.get();
        }

        int completedCalls(String sha) {
            AtomicInteger value = completedBySha.get(sha);
            return value == null ? 0 : value.get();
        }

        void awaitRemoteCompletions(Duration timeout) {
            long deadline = System.nanoTime() + timeout.toNanos();
            while (System.nanoTime() < deadline && active.get() > 0) {
                sleep(Duration.ofMillis(10));
            }
        }

        ObjectNode json() {
            ObjectNode result = JSON.createObjectNode();
            result.put("calls", calls.get());
            result.put("completed_calls", completed.get());
            result.put("canceled_before_capacity", canceledBeforeCapacity.get());
            result.put("max_active", maxActive.get());
            result.put("same_job_overlapping_attempts", sameJobOverlap.get());
            return result;
        }

        @Override
        public void close() {
            remote.shutdownNow();
        }

        private static AiModelResult coachingResult(long latencyMillis) {
            RunCoachingOutputV1 output = new RunCoachingOutputV1(
                    RunCoachingOutputV1.OUTPUT_KIND,
                    RunCoachingOutputV1.SCHEMA_VERSION,
                    RunCoachingOutputV1.ResultKind.REPORT_ONLY,
                    new RunCoachingOutputV1.Report(
                            RESULT_TEXT,
                            List.of(RunCoachingOutputV1.EvidenceRef.CURRENT_DISTANCE_OUTCOME)
                    ),
                    null
            );
            return AiModelResult.coaching(
                    "pd187-local-fake",
                    new ProviderCoachingResult(
                            new ValidatedCoachingOutputV1(
                                    output,
                                    DistanceEnvelopeResult.NoProposalReason.DISTANCE_MISSING
                            ),
                            new ProviderResponseMetadata(
                                    "pd187-local-fake", null, null, null, null,
                                    latencyMillis
                            )
                    )
            );
        }
    }

    private static final class Fixture implements AutoCloseable {
        private final HikariDataSource dataSource;
        private final AnnotationConfigApplicationContext context;
        private final JdbcClient jdbc;
        private final NamedParameterJdbcTemplate named;
        private final TransactionTemplate transaction;
        private final RunService runService;

        private Fixture(String url, String user, String password) {
            HikariConfig hikari = new HikariConfig();
            hikari.setJdbcUrl(url);
            hikari.setUsername(user);
            hikari.setPassword(password);
            hikari.setPoolName("pd187-load-pool");
            hikari.setInitializationFailTimeout(5_000);
            dataSource = new HikariDataSource(hikari);

            context = new AnnotationConfigApplicationContext();
            context.register(TransactionConfiguration.class);
            context.registerBean(DataSource.class, () -> dataSource);
            context.registerBean(PlatformTransactionManager.class,
                    () -> new org.springframework.jdbc.datasource.DataSourceTransactionManager(dataSource));
            context.registerBean(JdbcClient.class, () -> JdbcClient.create(dataSource));
            context.registerBean(NamedParameterJdbcTemplate.class,
                    () -> new NamedParameterJdbcTemplate(dataSource));
            context.registerBean(CoachingReadinessRepository.class);
            context.registerBean(CoachingReadinessActivator.class);
            context.registerBean(CoachingReadinessReconciler.class);
            context.registerBean(CoachingInputRepository.class);
            context.registerBean(CoachingInputFreezer.class);
            context.registerBean(CoachingSessionLaneRepository.class);
            context.registerBean(CoachingSessionLaneService.class);
            context.registerBean(CoachingWorkerProperties.class, () -> {
                CoachingWorkerProperties properties = new CoachingWorkerProperties();
                properties.setMaxAttempts(3);
                return properties;
            });
            context.registerBean(CoachingGenerationJobCreationService.class);
            context.registerBean(DistanceSnapshotRepository.class);
            context.registerBean(DistanceSnapshotMaterializer.class);
            context.registerBean(JdbcRunReflectionRepository.class);
            context.registerBean(ReflectionWaitStarter.class);
            context.registerBean(JdbcOwnedFinalizedRunAccess.class);
            context.registerBean(RunReflectionService.class);
            context.refresh();

            jdbc = context.getBean(JdbcClient.class);
            named = context.getBean(NamedParameterJdbcTemplate.class);
            transaction = new TransactionTemplate(context.getBean(PlatformTransactionManager.class));
            runService = new RunService(
                    new RunNativeRepository(named), new ObjectMapper(), ignored -> { }
            );
        }

        JdbcClient jdbc() {
            return jdbc;
        }

        CoachingReadinessReconciler readinessReconciler() {
            return context.getBean(CoachingReadinessReconciler.class);
        }

        List<PendingRun> createPendingRuns(String tag, int count) {
            List<PendingRun> result = new ArrayList<>();
            for (int index = 0; index < count; index++) {
                long owner = insertUser(tag, index);
                long session = jdbc.sql("""
                        INSERT INTO run_session (
                            user_id, type, device_type,
                            coaching_generation_lane,
                            coaching_selection_policy_version,
                            coaching_selected_at
                        ) VALUES (
                            :owner, 'NORMAL', 'PHONE', 'COACHING_V1',
                            'RCV2-COACHING-ADMISSION-001', clock_timestamp()
                        ) RETURNING session_id
                        """).param("owner", owner).query(Long.class).single();
                result.add(new PendingRun(owner, session, tag + "-" + index));
            }
            return result;
        }

        JobBatch createReadyJobs(String tag, List<Scenario> scenarios) {
            List<PendingRun> runs = createPendingRuns(tag, scenarios.size());
            for (PendingRun run : runs) {
                finishAndPrepareDistance(run);
                skipAndAdmit(run);
            }
            return jobsForTag(tag, scenarios);
        }

        JobBatch jobsForTag(String tag, List<Scenario> scenarios) {
            List<JobRow> rows = jdbc.sql("""
                    SELECT job.job_id, input.canonical_sha256
                    FROM ai_generation_job job
                    JOIN ai_generation_input input ON input.input_id=job.input_id
                    JOIN users owner ON owner.user_id=job.user_id
                    WHERE owner.email LIKE :prefix
                    ORDER BY job.job_id
                    """).param("prefix", emailPrefix(tag)).query(JobRow.class).list();
            assertEquals(scenarios.size(), rows.size());
            List<ReadyJob> jobs = new ArrayList<>();
            for (int index = 0; index < rows.size(); index++) {
                jobs.add(new ReadyJob(
                        rows.get(index).jobId(), rows.get(index).canonicalSha256(),
                        scenarios.get(index)
                ));
            }
            return new JobBatch(tag, List.copyOf(jobs));
        }

        void finishAndPrepareDistance(PendingRun run) {
            FinishRequest request = finishRequest(run.key());
            RunService.FinishSessionOutcome outcome = transaction.execute(
                    status -> runService.finishSession(
                            run.userId(), run.sessionId(), request
                    )
            );
            assertEquals(RunService.FinishSessionOutcome.FIRST_APPLIED, outcome);
            context.getBean(ReflectionWaitStarter.class).start(run.sessionId());
            context.getBean(DistanceSnapshotMaterializer.class)
                    .materialize(run.sessionId()).orElseThrow();
        }

        void skipAndAdmit(PendingRun run) {
            context.getBean(RunReflectionService.class).skip(
                    run.userId(), run.sessionId()
            );
            long sourceSet = context.getBean(CoachingReadinessActivator.class)
                    .activateIfReady(run.sessionId()).orElseThrow().sourceSetId();
            context.getBean(CoachingGenerationJobCreationService.class)
                    .createPendingFromSourceSet(sourceSet).orElseThrow();
        }

        void createDueReadinessRuns(String tag, int count) {
            Instant end = Instant.now().minus(31, ChronoUnit.MINUTES)
                    .truncatedTo(ChronoUnit.MICROS);
            for (int index = 0; index < count; index++) {
                long owner = insertUser(tag, index);
                String sha = sha(tag + "-due-" + index);
                long session = jdbc.sql("""
                        INSERT INTO run_session (
                            user_id, type, device_type, start_time, end_time,
                            finish_payload_schema_version, finish_payload_sha256,
                            reflection_wait_started_at, reflection_deadline_at,
                            coaching_generation_lane,
                            coaching_selection_policy_version, coaching_selected_at
                        ) VALUES (
                            :owner, 'NORMAL', 'PHONE', :start, :end,
                            1, :sha, :end, :deadline,
                            'COACHING_V1', 'RCV2-COACHING-ADMISSION-001', :start
                        ) RETURNING session_id
                        """)
                        .param("owner", owner)
                        .param("start", offset(end.minusSeconds(600)))
                        .param("end", offset(end))
                        .param("deadline", offset(end.plus(30, ChronoUnit.MINUTES)))
                        .param("sha", sha)
                        .query(Long.class).single();
                insertMissingSnapshot(session, owner, sha);
            }
        }

        int terminalCount(String tag) {
            return jdbc.sql("""
                    SELECT count(*) FROM ai_generation_job job
                    JOIN users owner ON owner.user_id=job.user_id
                    WHERE owner.email LIKE :prefix
                      AND job.state IN ('SUCCEEDED','FAILED_FINAL')
                    """).param("prefix", emailPrefix(tag)).query(Integer.class).single();
        }

        BatchStats stats(String tag) {
            String prefix = emailPrefix(tag);
            List<StateRow> states = jdbc.sql("""
                    SELECT input.canonical_sha256, job.state
                    FROM ai_generation_job job
                    JOIN ai_generation_input input ON input.input_id=job.input_id
                    JOIN users owner ON owner.user_id=job.user_id
                    WHERE owner.email LIKE :prefix
                    """).param("prefix", prefix).query(StateRow.class).list();
            Map<String, String> stateBySha = new HashMap<>();
            states.forEach(row -> stateBySha.put(row.canonicalSha256(), row.state()));

            int terminal = (int) states.stream().filter(
                    row -> row.state().equals("SUCCEEDED") || row.state().equals("FAILED_FINAL")
            ).count();
            int succeeded = (int) states.stream().filter(row -> row.state().equals("SUCCEEDED")).count();
            int failed = (int) states.stream().filter(row -> row.state().equals("FAILED_FINAL")).count();
            int processing = (int) states.stream().filter(row -> row.state().equals("PROCESSING")).count();
            int calls = aggregateInt(prefix, "COALESCE(sum(attempt.provider_call_count),0)");
            int retryable = aggregateInt(prefix,
                    "count(*) FILTER (WHERE attempt.outcome='FAILED_RETRYABLE')");
            int duplicate = aggregateInt(prefix,
                    "count(*) FILTER (WHERE attempt.provider_call_count > 1)");
            int results = jdbc.sql("""
                    SELECT count(*) FROM run_coaching_generation_result result
                    JOIN ai_generation_job job ON job.job_id=result.job_id
                    JOIN users owner ON owner.user_id=job.user_id
                    WHERE owner.email LIKE :prefix
                    """).param("prefix", prefix).query(Integer.class).single();
            List<Long> queueWait = metricMillis(prefix,
                    "min(attempt.started_at)-job.created_at");
            List<Long> e2e = metricMillis(prefix, "job.completed_at-job.created_at");
            return new BatchStats(
                    terminal, succeeded, failed, calls, results, retryable,
                    duplicate, processing, queueWait, e2e, Map.copyOf(stateBySha)
            );
        }

        ObjectNode runtimeJson() {
            ObjectNode result = JSON.createObjectNode();
            result.put("data_source", dataSource.getClass().getSimpleName());
            result.put("maximum_pool_size", dataSource.getMaximumPoolSize());
            result.put("minimum_idle", dataSource.getMinimumIdle());
            result.put("provider_executor_threads", 1);
            result.put("provider_executor_queue_capacity", 1);
            result.put("scheduler_driver", "TEST_MANUAL_FIXED_DELAY");
            result.put("repository_scheduler_pool_override_present", false);
            return result;
        }

        private int aggregateInt(String prefix, String expression) {
            return jdbc.sql("""
                    SELECT %s
                    FROM ai_generation_attempt attempt
                    JOIN ai_generation_job job ON job.job_id=attempt.job_id
                    JOIN users owner ON owner.user_id=job.user_id
                    WHERE owner.email LIKE :prefix
                    """.formatted(expression))
                    .param("prefix", prefix).query(Integer.class).single();
        }

        private List<Long> metricMillis(String prefix, String expression) {
            return jdbc.sql("""
                    SELECT round(extract(epoch FROM (%s))*1000)::bigint AS value
                    FROM ai_generation_job job
                    JOIN users owner ON owner.user_id=job.user_id
                    LEFT JOIN ai_generation_attempt attempt ON attempt.job_id=job.job_id
                    WHERE owner.email LIKE :prefix
                    GROUP BY job.job_id, job.created_at, job.completed_at
                    HAVING %s IS NOT NULL
                    ORDER BY value
                    """.formatted(expression, expression))
                    .param("prefix", prefix).query(Long.class).list();
        }

        private long insertUser(String tag, int index) {
            return jdbc.sql("INSERT INTO users (email) VALUES (:email) RETURNING user_id")
                    .param("email", "pd187-" + tag + "-" + index + "-"
                            + UUID.randomUUID() + "@example.invalid")
                    .query(Long.class).single();
        }

        private void insertMissingSnapshot(long session, long owner, String sha) {
            jdbc.sql("""
                    INSERT INTO run_distance_analysis_snapshot (
                        source_session_id, owner_user_id, source_run_type,
                        source_device_type, source_finish_schema_version,
                        source_finish_sha256, snapshot_contract_version,
                        source, unit, status, reason, canonical_metres
                    ) VALUES (
                        :session, :owner, 'NORMAL', 'PHONE', 1, :sha,
                        'RCV2-DISTANCE-SNAPSHOT-001', 'ROUTE_DERIVED',
                        'METRES', 'MISSING', 'SOURCE_MISSING', NULL
                    )
                    """).param("session", session).param("owner", owner)
                    .param("sha", sha).update();
        }

        private String emailPrefix(String tag) {
            return "pd187-" + tag + "-%@example.invalid";
        }

        @Override
        public void close() {
            context.close();
            dataSource.close();
        }

        private record JobRow(long jobId, String canonicalSha256) {
        }

        private record StateRow(String canonicalSha256, String state) {
        }
    }

    private static FinishRequest finishRequest(String key) {
        long start = 1_700_000_000_000L;
        return FinishRequest.builder()
                .clientSecretKey("pd187-" + key)
                .startTime(start)
                .endTime(start + 600_000L)
                .summary(FinishRequest.Summary.builder()
                        .totalSteps(1_000)
                        .totalDistance(null)
                        .totalCalories(50)
                        .avgHeartRate(125)
                        .duration(600)
                        .avgCadence(160)
                        .avgPace(null)
                        .elevation(null)
                        .build())
                .heartRateRecords(List.of(
                        FinishRequest.HeartRateRecord.builder()
                                .seq(1).heartRate(125).createdAt(start).build()
                ))
                .cadenceRecords(List.of(
                        FinishRequest.CadenceRecord.builder()
                                .seq(1).cadence(160).createdAt(start).build()
                ))
                .gpsPoints(List.of())
                .rewards(null)
                .build();
    }

    private static String sha(String value) {
        try {
            return java.util.HexFormat.of().formatHex(
                    java.security.MessageDigest.getInstance("SHA-256")
                            .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8))
            );
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static OffsetDateTime offset(Instant value) {
        return value.atOffset(ZoneOffset.UTC);
    }

    @Configuration
    @EnableTransactionManagement(proxyTargetClass = true)
    static class TransactionConfiguration {
    }
}
