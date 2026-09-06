package com.runningcity.report.job.service;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.runningcity.report.job.domain.AiJobErrorCode;
import com.runningcity.report.job.domain.AiJobFailurePhase;
import com.runningcity.report.job.port.AiModelFailure;
import com.runningcity.report.job.port.AiModelPort;
import com.runningcity.report.job.port.AiModelRequest;
import com.runningcity.report.job.port.AiModelResult;
import com.runningcity.report.job.port.AiProviderRequestAudit;
import com.runningcity.report.job.repository.AiGenerationJobClaimRepository;
import com.runningcity.report.job.repository.AiGenerationJobClaimRepository.ClaimedJob;
import com.runningcity.report.provider.ProviderValidationDetailCode;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AiJobWorkerFailureLogSafetyTest {
    private static final Instant NOW = Instant.parse("2026-09-06T00:00:00Z");
    private static final long USER_CANARY = 918_273_645L;
    private static final long SESSION_CANARY = 817_263_544L;
    private static final String RAW_PROMPT_CANARY = "raw-prompt-private-canary";
    private static final String RAW_RESPONSE_CANARY = "raw-response-private-canary";
    private static final String CREDENTIAL_CANARY = "credential-private-canary";

    @Test
    void handledDomainFailureLogsOneWarnAfterDurableTransition() {
        ClaimedJob claim = claim(1);
        AiJobAttemptService attempts = mock(AiJobAttemptService.class);
        AiModelPort provider = failingProvider(new AiModelFailure(
                AiModelFailure.Kind.PERMANENT,
                AiJobErrorCode.VALIDATION_DOMAIN,
                AiJobFailurePhase.DOMAIN,
                ProviderValidationDetailCode.OUTPUT_EVIDENCE,
                false
        ));

        Capture capture;
        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            AiJobWorker worker = worker(claim, attempts, provider, executor, List.of());
            capture = capture(worker::runOne);
        }

        assertEquals(AiJobWorker.RunOutcome.FAILED_FINAL, capture.outcome());
        assertThat(capture.events()).singleElement().satisfies(event -> {
            assertEquals(Level.WARN, event.getLevel());
            assertEquals(
                    "event=ai_job_attempt_failed jobId=11 attemptId=12 "
                            + "attemptNo=1 maxAttempts=1 "
                            + "coarseFailureCode=VALIDATION_DOMAIN "
                            + "validationDetailCode=OUTPUT_EVIDENCE phase=DOMAIN "
                            + "retryable=false nextState=FAILED_FINAL "
                            + "providerCallStarted=true",
                    event.getFormattedMessage()
            );
            assertThat(event.getThrowableProxy()).isNull();
        });
        assertNoSensitiveText(capture.events());
        verify(attempts).completeFailure(
                eq(claim), eq("safe-worker"), any(), eq(NOW),
                eq(ProviderValidationDetailCode.OUTPUT_EVIDENCE)
        );
    }

    @Test
    void queueAdmissionFailureLogsOneRetryableWarnWithoutProviderStart() {
        ClaimedJob claim = claim(2);
        AiJobAttemptService attempts = mock(AiJobAttemptService.class);
        ExecutorService executor = Executors.newSingleThreadExecutor();
        executor.shutdown();
        AiJobWorker worker = worker(
                claim, attempts, failingProvider(new AssertionError("must not run")),
                executor, List.of(Duration.ofSeconds(30))
        );

        Capture capture = capture(worker::runOne);

        assertEquals(AiJobWorker.RunOutcome.FAILED_RETRYABLE, capture.outcome());
        assertThat(capture.events()).singleElement().satisfies(event -> {
            assertEquals(Level.WARN, event.getLevel());
            assertThat(event.getFormattedMessage()).contains(
                    "coarseFailureCode=INFRASTRUCTURE_TEMPORARY",
                    "validationDetailCode=NONE",
                    "phase=QUEUE_START",
                    "retryable=true",
                    "nextState=FAILED_RETRYABLE",
                    "providerCallStarted=false"
            );
            assertThat(event.getThrowableProxy()).isNull();
        });
        assertNoSensitiveText(capture.events());
        verify(attempts).completeBeforeProviderCallFailure(
                eq(claim), eq("safe-worker"), any(), eq(NOW)
        );
    }

    @Test
    void unexpectedProviderAndPersistenceFailuresLogSanitizedErrorsWithoutStacks() {
        ClaimedJob claim = claim(1);
        AiJobAttemptService attempts = mock(AiJobAttemptService.class);
        AiModelPort provider = failingProvider(
                new IllegalStateException(RAW_RESPONSE_CANARY + CREDENTIAL_CANARY)
        );
        Capture providerCapture;
        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            providerCapture = capture(
                    worker(claim, attempts, provider, executor, List.of())::runOne
            );
        }
        assertThat(providerCapture.events()).singleElement().satisfies(event -> {
            assertEquals(Level.ERROR, event.getLevel());
            assertThat(event.getFormattedMessage()).contains(
                    "event=ai_job_attempt_failed",
                    "phase=RESPONSE",
                    "nextState=FAILED_FINAL"
            );
            assertThat(event.getThrowableProxy()).isNull();
        });
        assertNoSensitiveText(providerCapture.events());

        AiJobAttemptService failingAttempts = mock(AiJobAttemptService.class);
        doThrow(new IllegalStateException(RAW_RESPONSE_CANARY))
                .when(failingAttempts).completeFailure(
                        eq(claim), eq("safe-worker"), any(), eq(NOW),
                        eq(ProviderValidationDetailCode.TARGET_RANGE)
                );
        Capture persistenceCapture;
        try (ExecutorService executor = Executors.newSingleThreadExecutor()) {
            AiJobWorker worker = worker(
                    claim, failingAttempts,
                    failingProvider(new AiModelFailure(
                            AiModelFailure.Kind.PERMANENT,
                            AiJobErrorCode.VALIDATION_DOMAIN,
                            AiJobFailurePhase.DOMAIN,
                            ProviderValidationDetailCode.TARGET_RANGE,
                            false
                    )),
                    executor, List.of()
            );
            persistenceCapture = capture(() -> {
                assertThrows(IllegalStateException.class, worker::runOne);
                return null;
            });
        }
        assertThat(persistenceCapture.events()).singleElement().satisfies(event -> {
            assertEquals(Level.ERROR, event.getLevel());
            assertThat(event.getFormattedMessage()).contains(
                    "event=ai_job_attempt_persist_failed",
                    "validationDetailCode=TARGET_RANGE",
                    "phase=PERSIST",
                    "providerCallStarted=true"
            );
            assertThat(event.getThrowableProxy()).isNull();
        });
        assertNoSensitiveText(persistenceCapture.events());
    }

    private AiJobWorker worker(
            ClaimedJob claim,
            AiJobAttemptService attempts,
            AiModelPort provider,
            ExecutorService executor,
            List<Duration> backoff
    ) {
        AiGenerationJobClaimRepository claims = mock(
                AiGenerationJobClaimRepository.class
        );
        when(claims.claimNextCoaching(
                "safe-worker", NOW, NOW.plusSeconds(120)
        )).thenReturn(Optional.of(claim));
        return new AiJobWorker(
                "safe-worker", claims, attempts, new AiJobRetryPolicy(backoff),
                provider, Duration.ofSeconds(100), Duration.ofSeconds(5),
                Duration.ofSeconds(120), AiJobWorker.ClaimScope.COACHING,
                Clock.fixed(NOW, ZoneOffset.UTC), executor
        );
    }

    private AiModelPort failingProvider(Throwable failure) {
        return new AiModelPort() {
            @Override
            public AiModelResult generate(AiModelRequest request, Duration timeout) {
                if (failure instanceof RuntimeException runtime) throw runtime;
                if (failure instanceof Error error) throw error;
                throw new AssertionError("unsupported test failure");
            }

            @Override
            public Optional<AiProviderRequestAudit> requestAudit(AiModelRequest request) {
                return Optional.of(new AiProviderRequestAudit(
                        "2", "RUN_COACHING_PROMPT_V2", "b".repeat(64)
                ));
            }
        };
    }

    private ClaimedJob claim(int maxAttempts) {
        return new ClaimedJob(
                11L, 12L, USER_CANARY, SESSION_CANARY, 13L,
                "RUN_COACHING_V1", 1, maxAttempts, "RUN_COACHING_V1", 2,
                "a".repeat(64), "{\"private\":\"" + RAW_PROMPT_CANARY
                        + CREDENTIAL_CANARY + "\"}"
        );
    }

    private Capture capture(java.util.concurrent.Callable<AiJobWorker.RunOutcome> invocation) {
        Logger logger = (Logger) LoggerFactory.getLogger(AiJobWorker.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            return new Capture(invocation.call(), List.copyOf(appender.list));
        } catch (RuntimeException | Error failure) {
            throw failure;
        } catch (Exception impossible) {
            throw new AssertionError(impossible);
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    private void assertNoSensitiveText(List<ILoggingEvent> events) {
        String visible = events.stream()
                .map(ILoggingEvent::getFormattedMessage)
                .collect(java.util.stream.Collectors.joining("\n"));
        assertThat(visible).doesNotContain(
                Long.toString(USER_CANARY), Long.toString(SESSION_CANARY),
                RAW_PROMPT_CANARY, RAW_RESPONSE_CANARY, CREDENTIAL_CANARY,
                "Authorization", "Bearer"
        );
    }

    private record Capture(
            AiJobWorker.RunOutcome outcome,
            List<ILoggingEvent> events
    ) {
    }
}
