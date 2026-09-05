package com.runningcity.global.config;

import com.runningcity.global.client.gms.OpenAiClient;
import com.runningcity.onboarding.repository.UserPreferenceRepository;
import com.runningcity.report.job.config.AiRecoveryConfiguration;
import com.runningcity.report.coaching.activation.CoachingSessionLaneService;
import com.runningcity.report.job.port.AiModelPort;
import com.runningcity.report.job.repository.AiGenerationJobClaimRepository;
import com.runningcity.report.job.service.AiJobQueryService;
import com.runningcity.report.job.service.AiJobWorker;
import com.runningcity.report.repository.RunSessionRepository;
import com.runningcity.report.service.AiReportService;
import com.runningcity.report.service.AiReportWriteService;
import com.runningcity.run.dto.common.RunSessionPayload;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.task.TaskExecutionAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AsyncConfigTest {
    @Test
    void legacyContextStartsWithApplicationExecutorOnly() {
        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(TaskExecutionAutoConfiguration.class))
                .withUserConfiguration(AsyncConfig.class, AiRecoveryConfiguration.class)
                .withBean(AiReportService.class, () -> mock(AiReportService.class))
                .withBean(
                        CoachingSessionLaneService.class,
                        () -> mock(CoachingSessionLaneService.class)
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasBean("applicationTaskExecutor");
                    assertThat(context).doesNotHaveBean("aiProviderCallExecutor");
                });
    }

    @Test
    void legacyAsyncUsesApplicationExecutorWhileRecoveryWorkerUsesProviderExecutor()
            throws InterruptedException {
        AtomicReference<String> asyncThread = new AtomicReference<>();
        CountDownLatch invoked = new CountDownLatch(1);
        UserPreferenceRepository preferences = mock(UserPreferenceRepository.class);
        when(preferences.findByUser_UserId(anyLong())).thenAnswer(invocation -> {
            asyncThread.set(Thread.currentThread().getName());
            invoked.countDown();
            return Optional.empty();
        });
        AiReportService legacyService = new AiReportService(
                mock(OpenAiClient.class), preferences, mock(RunSessionRepository.class),
                mock(AiReportWriteService.class)
        );

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(TaskExecutionAutoConfiguration.class))
                .withUserConfiguration(AsyncConfig.class, AiRecoveryConfiguration.class)
                .withPropertyValues(
                        "spring.task.execution.thread-name-prefix=legacy-ai-",
                        "runningcity.ai.recovery.mode=RECOVERY_CONTRACT",
                        "runningcity.ai.recovery.max-attempts=3",
                        "runningcity.ai.recovery.provider-timeout=250ms",
                        "runningcity.ai.recovery.lease-duration=2s",
                        "runningcity.ai.recovery.poll-interval=1h",
                        "runningcity.ai.recovery.backoff[0]=1s",
                        "runningcity.ai.recovery.backoff[1]=2s",
                        "runningcity.ai.recovery.worker-id=context-worker"
                )
                .withBean(JdbcClient.class, () -> mock(JdbcClient.class))
                .withBean(AiModelPort.class, () -> mock(AiModelPort.class))
                .withBean(
                        AiGenerationJobClaimRepository.class,
                        () -> mock(AiGenerationJobClaimRepository.class)
                )
                .withBean(AiJobQueryService.class, () -> mock(AiJobQueryService.class))
                .withBean(AiReportService.class, () -> legacyService)
                .withBean(
                        CoachingSessionLaneService.class,
                        () -> mock(CoachingSessionLaneService.class)
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    Executor application = context.getBean("applicationTaskExecutor", Executor.class);
                    ExecutorService provider = context.getBean(
                            "aiProviderCallExecutor", ExecutorService.class
                    );
                    assertThat(application).isNotSameAs(provider);
                    assertThat(ReflectionTestUtils.getField(
                            context.getBean(AiJobWorker.class), "callExecutor"
                    )).isSameAs(provider);

                    context.getBean(AiReportService.class).generateAndSaveAsync(
                            1L, 2L, mock(RunSessionPayload.class)
                    );
                    assertThat(invoked.await(5, TimeUnit.SECONDS)).isTrue();
                    assertThat(asyncThread.get()).startsWith("legacy-ai-");
                });
    }
}
