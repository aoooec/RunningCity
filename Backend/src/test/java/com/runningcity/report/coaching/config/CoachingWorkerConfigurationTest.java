package com.runningcity.report.coaching.config;

import com.runningcity.report.job.port.AiModelPort;
import com.runningcity.report.job.repository.AiGenerationJobClaimRepository;
import com.runningcity.report.job.service.AiJobWorker;
import com.runningcity.report.provider.gateway.ProviderResponseMetadata;
import com.runningcity.report.provider.gateway.ProviderTransport;
import com.runningcity.report.provider.gateway.ProviderTransportResult;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.SystemEnvironmentPropertySource;
import org.springframework.jdbc.core.simple.JdbcClient;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

class CoachingWorkerConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(CoachingWorkerConfiguration.class);

    @Test
    void workerIsDefaultOffAndDoesNotRequireProvider() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(CoachingAiRuntime.class);
            assertThat(context).doesNotHaveBean(AiJobWorker.class);
            assertThat(context).doesNotHaveBean(AiModelPort.class);
        });
    }

    @Test
    void defaultTimeoutsKeepTransportInsideAttemptAndLeaseBoundaries() {
        CoachingWorkerProperties properties = new CoachingWorkerProperties();

        properties.validateWorker();

        assertEquals(Duration.ofSeconds(5), properties.getProviderConnectTimeout());
        assertEquals(Duration.ofSeconds(90), properties.getProviderReadTimeout());
        assertEquals(Duration.ofSeconds(100), properties.getProviderAttemptDeadline());
        assertEquals(Duration.ofSeconds(5), properties.getProviderQueueStartWait());
        assertEquals(Duration.ofSeconds(120), properties.getLeaseDuration());
        assertEquals(2, properties.getProviderConcurrency());
        assertEquals(32, properties.getMaxJobsPerDrain());
        assertEquals(Duration.ofSeconds(5), properties.getMaxDrainDuration());
    }

    @Test
    void invalidTimeoutOrderFailsClosed() {
        CoachingWorkerProperties properties = new CoachingWorkerProperties();
        properties.setProviderReadTimeout(Duration.ofSeconds(5));

        assertThrows(IllegalStateException.class, properties::validateWorker);
    }

    @Test
    void queueStartAttemptAndResultMarginMustFitStrictlyInsideLease() {
        CoachingWorkerProperties properties = new CoachingWorkerProperties();
        properties.setLeaseDuration(Duration.ofSeconds(110));

        assertThrows(IllegalStateException.class, properties::validateWorker);
    }

    @Test
    void enabledWorkerFailsClosedWithoutExactlyOneTransport() {
        runner.withPropertyValues("runningcity.coaching.worker.enabled=true")
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void enabledWorkerFailsClosedWithTwoTransports() {
        ProviderTransport first = call -> null;
        ProviderTransport second = call -> null;
        runner.withPropertyValues("runningcity.coaching.worker.enabled=true")
                .withBean(JdbcClient.class, () -> mock(JdbcClient.class))
                .withBean(
                        AiGenerationJobClaimRepository.class,
                        () -> mock(AiGenerationJobClaimRepository.class)
                )
                .withBean("firstTransport", ProviderTransport.class, () -> first)
                .withBean("secondTransport", ProviderTransport.class, () -> second)
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void enabledWorkerBuildsCoachingScopedRuntimeWithOneTransport() {
        ProviderTransport transport = call -> new ProviderTransportResult(
                "{}".getBytes(StandardCharsets.UTF_8),
                new ProviderResponseMetadata("fake", null, null, null, null, 1L)
        );
        runner.withPropertyValues(
                        "runningcity.coaching.worker.enabled=true",
                        "runningcity.coaching.worker.poll-interval=1h"
                )
                .withBean(JdbcClient.class, () -> mock(JdbcClient.class))
                .withBean(
                        AiGenerationJobClaimRepository.class,
                        () -> mock(AiGenerationJobClaimRepository.class)
                )
                .withBean(ProviderTransport.class, () -> transport)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(CoachingAiRuntime.class);
                    assertThat(context).hasSingleBean(CoachingJobDispatcher.class);
                    assertThat(context).hasSingleBean(AiJobWorker.class);
                    assertThat(context).doesNotHaveBean(AiModelPort.class);
                    ExecutorService executor = context.getBean(
                            "coachingProviderCallExecutor", ExecutorService.class
                    );
                    assertThat(executor).isInstanceOf(ThreadPoolExecutor.class);
                    assertThat(((ThreadPoolExecutor) executor).getCorePoolSize()).isEqualTo(2);
                    assertThat(((ThreadPoolExecutor) executor).getMaximumPoolSize()).isEqualTo(2);
                    assertThat(((ThreadPoolExecutor) executor).getQueue())
                            .isInstanceOf(ArrayBlockingQueue.class)
                            .hasSize(0);
                    assertThat(((ThreadPoolExecutor) executor).getQueue()
                            .remainingCapacity()).isEqualTo(2);
                    ThreadPoolExecutor dispatchWorkers = (ThreadPoolExecutor) context.getBean(
                            "coachingDispatchWorkerExecutor", ExecutorService.class
                    );
                    assertThat(dispatchWorkers.getCorePoolSize()).isEqualTo(2);
                    assertThat(dispatchWorkers.getMaximumPoolSize()).isEqualTo(2);
                });
    }

    @Test
    void environmentOverrideAlsoBoundsQueueAndSizesDispatchWorkers() {
        ProviderTransport transport = call -> new ProviderTransportResult(
                "{}".getBytes(StandardCharsets.UTF_8),
                new ProviderResponseMetadata("fake", null, null, null, null, 1L)
        );
        runner.withPropertyValues(
                        "runningcity.coaching.worker.enabled=true",
                        "runningcity.coaching.worker.poll-interval=1h"
                )
                .withInitializer(context -> context.getEnvironment().getPropertySources()
                        .addFirst(new SystemEnvironmentPropertySource(
                                "test-environment",
                                Map.of(
                                        "RUNNINGCITY_COACHING_WORKER_PROVIDER_CONCURRENCY",
                                        "4"
                                )
                        )))
                .withBean(JdbcClient.class, () -> mock(JdbcClient.class))
                .withBean(
                        AiGenerationJobClaimRepository.class,
                        () -> mock(AiGenerationJobClaimRepository.class)
                )
                .withBean(ProviderTransport.class, () -> transport)
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    ThreadPoolExecutor executor = (ThreadPoolExecutor) context.getBean(
                            "coachingProviderCallExecutor", ExecutorService.class
                    );
                    assertThat(executor.getCorePoolSize()).isEqualTo(4);
                    assertThat(executor.getMaximumPoolSize()).isEqualTo(4);
                    assertThat(executor.getQueue().remainingCapacity()).isEqualTo(4);
                    ThreadPoolExecutor dispatchWorkers = (ThreadPoolExecutor) context.getBean(
                            "coachingDispatchWorkerExecutor", ExecutorService.class
                    );
                    assertThat(dispatchWorkers.getCorePoolSize()).isEqualTo(4);
                    assertThat(dispatchWorkers.getMaximumPoolSize()).isEqualTo(4);
                });
    }
}
