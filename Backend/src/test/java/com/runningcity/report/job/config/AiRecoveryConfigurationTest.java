package com.runningcity.report.job.config;

import com.runningcity.report.job.service.AiJobCreationService;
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
        runner.run(context -> {
            assertThat(context).hasSingleBean(RunCompletionJobPort.class);
            assertThat(context).doesNotHaveBean(AiJobCreationService.class);
        });
    }

    @Test
    void recoveryModeHasExactlyOneCreationCompletionPort() {
        runner.withPropertyValues(
                        "runningcity.ai.recovery.mode=RECOVERY_CONTRACT",
                        "runningcity.ai.recovery.max-attempts=3"
                )
                .withBean(JdbcClient.class, () -> mock(JdbcClient.class))
                .run(context -> {
                    assertThat(context).hasSingleBean(RunCompletionJobPort.class);
                    assertThat(context.getBean(RunCompletionJobPort.class))
                            .isInstanceOf(AiJobCreationService.class);
                });
    }

    @Test
    void recoveryModeWithoutExplicitAttemptBudgetFailsClosed() {
        runner.withPropertyValues("runningcity.ai.recovery.mode=RECOVERY_CONTRACT")
                .withBean(JdbcClient.class, () -> mock(JdbcClient.class))
                .run(context -> assertThat(context).hasFailed());
    }
}
