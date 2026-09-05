package com.runningcity.report.job.config;

import com.runningcity.report.coaching.activation.CoachingSessionLaneService;
import com.runningcity.report.job.service.AiJobAttemptService;
import com.runningcity.report.job.service.AiJobCreationService;
import com.runningcity.report.job.port.AiModelPort;
import com.runningcity.report.job.service.AiJobQueryService;
import com.runningcity.report.job.service.AiJobRecoveryScheduler;
import com.runningcity.report.job.service.AiJobWorker;
import com.runningcity.report.job.service.AiRecoveryRuntime;
import com.runningcity.report.job.repository.AiGenerationJobClaimRepository;
import com.runningcity.report.service.AiGenerationModeRouter;
import com.runningcity.report.service.AiReportService;
import com.runningcity.report.service.LegacyAiGenerationModeRouter;
import com.runningcity.report.service.RecoveryAiGenerationModeRouter;
import com.runningcity.run.port.RunCompletionJobPort;
import org.junit.jupiter.api.Test;
import org.springframework.aop.support.AopUtils;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class AiRecoveryConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(AiRecoveryConfiguration.class);

    @Test
    void defaultLegacyModeHasExactlyOneNoOpCompletionPort() {
        runner.withBean(AiReportService.class, () -> mock(AiReportService.class))
                .withBean(
                        CoachingSessionLaneService.class,
                        () -> mock(CoachingSessionLaneService.class)
                )
                .run(context -> {
                    assertThat(context).hasSingleBean(RunCompletionJobPort.class);
            assertThat(context).doesNotHaveBean(AiJobCreationService.class);
            assertThat(context).doesNotHaveBean(AiRecoveryRuntime.class);
            assertThat(context).doesNotHaveBean(AiJobWorker.class);
            assertThat(context).doesNotHaveBean(AiJobRecoveryScheduler.class);
                    assertThat(context).hasSingleBean(AiGenerationModeRouter.class);
                    assertThat(context.getBean(AiGenerationModeRouter.class))
                            .isInstanceOf(LegacyAiGenerationModeRouter.class);
                });
    }

    @Test
    void recoveryModeStartsCompleteTransactionalBeanGraph() {
        runner.withUserConfiguration(TransactionManagementTestConfiguration.class)
                .withPropertyValues(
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
                .withBean(
                        CoachingSessionLaneService.class,
                        () -> mock(CoachingSessionLaneService.class)
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(RunCompletionJobPort.class);
                    assertThat(context.getBean(RunCompletionJobPort.class))
                            .isInstanceOf(AiJobCreationService.class);
                    assertThat(context).hasSingleBean(AiGenerationModeRouter.class);
                    assertThat(context.getBean(AiGenerationModeRouter.class))
                            .isInstanceOf(RecoveryAiGenerationModeRouter.class);
                    assertThat(context).hasSingleBean(AiRecoveryRuntime.class);
                    assertThat(context).hasSingleBean(AiJobWorker.class);
                    assertThat(context).hasSingleBean(AiJobRecoveryScheduler.class);
                    assertThat(AopUtils.isCglibProxy(
                            context.getBean(AiJobAttemptService.class)
                    )).isTrue();
                    assertThat(AopUtils.isCglibProxy(
                            context.getBean(AiJobRecoveryScheduler.class)
                    )).isTrue();
                });
    }

    @Test
    void transactionalAttemptServiceStartsAsCglibProxy() {
        new ApplicationContextRunner()
                .withUserConfiguration(TransactionalAttemptServiceConfiguration.class)
                .withBean(JdbcClient.class, () -> mock(JdbcClient.class))
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(AopUtils.isCglibProxy(
                            context.getBean(AiJobAttemptService.class)
                    )).isTrue();
                });
    }

    @Test
    void recoveryModeWithoutExplicitAttemptBudgetFailsClosed() {
        runner.withPropertyValues("runningcity.ai.recovery.mode=RECOVERY_CONTRACT")
                .withBean(JdbcClient.class, () -> mock(JdbcClient.class))
                .withBean(AiJobQueryService.class, () -> mock(AiJobQueryService.class))
                .run(context -> assertThat(context).hasFailed());
    }

    @Test
    void recoveryModeWithTwoProvidersFailsClosed() {
        runner.withPropertyValues(
                        "runningcity.ai.recovery.mode=RECOVERY_CONTRACT",
                        "runningcity.ai.recovery.max-attempts=2",
                        "runningcity.ai.recovery.provider-timeout=250ms",
                        "runningcity.ai.recovery.lease-duration=2s",
                        "runningcity.ai.recovery.poll-interval=1h",
                        "runningcity.ai.recovery.backoff[0]=1s",
                        "runningcity.ai.recovery.worker-id=context-worker"
                )
                .withBean(JdbcClient.class, () -> mock(JdbcClient.class))
                .withBean(
                        AiGenerationJobClaimRepository.class,
                        () -> mock(AiGenerationJobClaimRepository.class)
                )
                .withBean(AiJobQueryService.class, () -> mock(AiJobQueryService.class))
                .withBean("firstPort", AiModelPort.class, () -> mock(AiModelPort.class))
                .withBean("secondPort", AiModelPort.class, () -> mock(AiModelPort.class))
                .run(context -> assertThat(context).hasFailed());
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement(proxyTargetClass = true)
    static class TransactionalAttemptServiceConfiguration {
        @Bean
        PlatformTransactionManager transactionManager() {
            return mock(PlatformTransactionManager.class);
        }

        @Bean
        AiJobAttemptService aiJobAttemptService(JdbcClient jdbcClient) {
            return new AiJobAttemptService(jdbcClient);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableTransactionManagement(proxyTargetClass = true)
    static class TransactionManagementTestConfiguration {
        @Bean
        PlatformTransactionManager transactionManager() {
            return mock(PlatformTransactionManager.class);
        }
    }
}
