package com.runningcity.report.job.config;

import com.runningcity.report.job.service.AiJobCreationService;
import com.runningcity.report.job.port.AiModelPort;
import com.runningcity.report.job.service.AiJobQueryService;
import com.runningcity.report.service.AiGenerationModeRouter;
import com.runningcity.report.service.AiReportService;
import com.runningcity.report.service.LegacyAiGenerationModeRouter;
import com.runningcity.report.service.RecoveryAiGenerationModeRouter;
import com.runningcity.run.port.RunCompletionJobPort;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.simple.JdbcClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class AiRecoveryConfigurationTest {
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(AiRecoveryConfiguration.class);

    @Test
    void defaultLegacyModeHasExactlyOneNoOpCompletionPort() {
        runner.withBean(AiReportService.class, () -> mock(AiReportService.class))
                .run(context -> {
                    assertThat(context).hasSingleBean(RunCompletionJobPort.class);
                    assertThat(context).doesNotHaveBean(AiJobCreationService.class);
                    assertThat(context).hasSingleBean(AiGenerationModeRouter.class);
                    assertThat(context.getBean(AiGenerationModeRouter.class))
                            .isInstanceOf(LegacyAiGenerationModeRouter.class);
                });
    }

    @Test
    void recoveryModeHasExactlyOneCreationCompletionPort() {
        runner.withPropertyValues(
                        "runningcity.ai.recovery.mode=RECOVERY_CONTRACT",
                        "runningcity.ai.recovery.max-attempts=3",
                        "runningcity.ai.recovery.provider-timeout=250ms",
                        "runningcity.ai.recovery.lease-duration=2s",
                        "runningcity.ai.recovery.backoff[0]=1s",
                        "runningcity.ai.recovery.backoff[1]=2s"
                )
                .withBean(JdbcClient.class, () -> mock(JdbcClient.class))
                .withBean(AiModelPort.class, () -> mock(AiModelPort.class))
                .withBean(AiJobQueryService.class, () -> mock(AiJobQueryService.class))
                .run(context -> {
                    assertThat(context).hasSingleBean(RunCompletionJobPort.class);
                    assertThat(context.getBean(RunCompletionJobPort.class))
                            .isInstanceOf(AiJobCreationService.class);
                    assertThat(context).hasSingleBean(AiGenerationModeRouter.class);
                    assertThat(context.getBean(AiGenerationModeRouter.class))
                            .isInstanceOf(RecoveryAiGenerationModeRouter.class);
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
                        "runningcity.ai.recovery.backoff[0]=1s"
                )
                .withBean(JdbcClient.class, () -> mock(JdbcClient.class))
                .withBean(AiJobQueryService.class, () -> mock(AiJobQueryService.class))
                .withBean("firstPort", AiModelPort.class, () -> mock(AiModelPort.class))
                .withBean("secondPort", AiModelPort.class, () -> mock(AiModelPort.class))
                .run(context -> assertThat(context).hasFailed());
    }
}
