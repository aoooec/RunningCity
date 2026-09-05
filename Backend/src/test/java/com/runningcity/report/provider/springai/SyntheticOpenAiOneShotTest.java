package com.runningcity.report.provider.springai;

import com.runningcity.report.coaching.config.CoachingWorkerProperties;
import com.runningcity.report.coaching.envelope.DistanceEnvelopeResult;
import com.runningcity.report.coaching.input.RunCoachingInputV1;
import com.runningcity.report.coaching.output.RunCoachingOutputV1;
import com.runningcity.report.coaching.provider.CoachingProviderRequestProjector;
import com.runningcity.report.provider.gateway.ProviderCallException;
import com.runningcity.report.provider.gateway.ProviderCoachingGateway;
import com.runningcity.report.provider.gateway.ProviderCoachingResult;
import com.runningcity.report.provider.gateway.ProviderOneShotReceipt;
import com.runningcity.report.provider.gateway.OneShotProviderTransport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfSystemProperty(named = "runningcity.openai.one-shot.enabled", matches = "true")
class SyntheticOpenAiOneShotTest {
    private static final String KEYCHAIN_SERVICE = "RunningCity-PD187-OpenAI";
    private static final String KEYCHAIN_ACCOUNT = "one-shot";

    @Test
    void validatesOneSyntheticCoachingResponseWithoutPersistence() throws Exception {
        CoachingWorkerProperties timeouts = new CoachingWorkerProperties();
        timeouts.validateWorker();
        String model = requireModel();
        String apiKey = readKeyFromMacOsKeychain();
        OneShotProviderTransport transport = new OneShotProviderTransport(
                SpringAiSpikeTransport.openAiOneShot(
                        apiKey, model, timeouts.getProviderConnectTimeout(),
                        timeouts.getProviderReadTimeout()
                )
        );
        RunCoachingInputV1 input = syntheticInput();
        var projected = new CoachingProviderRequestProjector().project(input);
        ProviderCoachingGateway gateway = new ProviderCoachingGateway(transport);

        try {
            ProviderCoachingResult result = executeWithinAttemptDeadline(
                    gateway, input, projected.utf8(), timeouts
            );
            assertEquals(RunCoachingOutputV1.ResultKind.PROPOSAL,
                    result.output().output().resultKind());
            assertTrue(result.output().output().proposal().targetMetres() >= 5_000L);
            assertTrue(result.output().output().proposal().targetMetres() <= 5_500L);
            ProviderOneShotReceipt receipt = ProviderOneShotReceipt.success(
                    projected.schemaVersion(), projected.promptVersion(),
                    result.metadata(), transport.providerCallCount()
            );
            System.out.println("PD-187 one-shot receipt: " + receipt);
        } catch (ProviderCallException failure) {
            System.out.println("PD-187 one-shot receipt: "
                    + ProviderOneShotReceipt.failure(
                    projected.schemaVersion(), projected.promptVersion(),
                    transport.providerCallCount(), failure.failure().code().name()
            ));
            throw new AssertionError("provider one-shot failed: "
                    + failure.failure().code().name());
        } catch (OneShotExecutionFailure failure) {
            System.out.println("PD-187 one-shot receipt: "
                    + ProviderOneShotReceipt.failure(
                    projected.schemaVersion(), projected.promptVersion(),
                    transport.providerCallCount(), failure.stableErrorCode
            ));
            throw new AssertionError("provider one-shot failed: "
                    + failure.stableErrorCode);
        }
        assertEquals(1, transport.providerCallCount());
    }

    private ProviderCoachingResult executeWithinAttemptDeadline(
            ProviderCoachingGateway gateway,
            RunCoachingInputV1 input,
            byte[] prompt,
            CoachingWorkerProperties timeouts
    ) {
        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            Future<ProviderCoachingResult> future = executor.submit(() -> gateway.generate(
                    input, new String(prompt, StandardCharsets.UTF_8)
            ));
            try {
                return future.get(
                        timeouts.getProviderAttemptDeadline().toMillis(),
                        TimeUnit.MILLISECONDS
                );
            } catch (TimeoutException timeout) {
                future.cancel(true);
                throw new OneShotExecutionFailure("PROVIDER_TIMEOUT");
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new OneShotExecutionFailure("INFRASTRUCTURE_TEMPORARY");
            } catch (ExecutionException failure) {
                if (failure.getCause() instanceof ProviderCallException stable) {
                    throw stable;
                }
                throw new OneShotExecutionFailure("ADAPTER_INTERNAL");
            }
        }
    }

    private String requireModel() {
        String model = System.getenv("RUNNINGCITY_OPENAI_MODEL");
        if (model == null || model.isBlank()) {
            throw new IllegalStateException("one-shot model is not configured");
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
        java.util.Arrays.fill(secret, (byte) 0);
        if (exit != 0 || value.isBlank()) {
            throw new IllegalStateException("one-shot Keychain entry is unavailable");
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

    private static final class OneShotExecutionFailure extends RuntimeException {
        private final String stableErrorCode;

        private OneShotExecutionFailure(String stableErrorCode) {
            super(stableErrorCode, null, false, false);
            this.stableErrorCode = stableErrorCode;
        }
    }
}
