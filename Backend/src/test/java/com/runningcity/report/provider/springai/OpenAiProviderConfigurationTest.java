package com.runningcity.report.provider.springai;

import com.runningcity.report.coaching.config.CoachingAiRuntime;
import com.runningcity.report.coaching.config.CoachingWorkerConfiguration;
import com.runningcity.report.job.repository.AiGenerationJobClaimRepository;
import com.runningcity.report.provider.gateway.ProviderTransport;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.core.simple.JdbcClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class OpenAiProviderConfigurationTest {
    private static final String SECRET_CANARY = "test-openai-secret-canary";

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(OpenAiProviderConfiguration.class);

    @Test
    void providerIsDefaultOff() {
        runner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(ProviderTransport.class);
        });
    }

    @Test
    void providerDoesNotStartWithoutWorkerOptIn() {
        runner.withPropertyValues(
                        "runningcity.coaching.provider.openai.enabled=true",
                        "runningcity.coaching.provider.openai.api-key=" + SECRET_CANARY,
                        "runningcity.coaching.provider.openai.model=gpt-test"
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).doesNotHaveBean(ProviderTransport.class);
                });
    }

    @Test
    void explicitOptInBuildsRealOpenAiTransportWithoutMakingARequest() {
        runner.withPropertyValues(
                        "runningcity.coaching.worker.enabled=true",
                        "runningcity.coaching.provider.openai.enabled=true",
                        "runningcity.coaching.provider.openai.api-key=" + SECRET_CANARY,
                        "runningcity.coaching.provider.openai.model=gpt-test"
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(ProviderTransport.class);
                    assertThat(context.getBean(ProviderTransport.class))
                            .isInstanceOf(SpringAiSpikeTransport.class);
                });
    }

    @Test
    void explicitOptInWiresTheRealTransportIntoTheDurableWorker() {
        new ApplicationContextRunner()
                .withUserConfiguration(
                        OpenAiProviderConfiguration.class,
                        CoachingWorkerConfiguration.class
                )
                .withPropertyValues(
                        "runningcity.coaching.worker.enabled=true",
                        "runningcity.coaching.worker.poll-interval=1h",
                        "runningcity.coaching.provider.openai.enabled=true",
                        "runningcity.coaching.provider.openai.api-key=" + SECRET_CANARY,
                        "runningcity.coaching.provider.openai.model=gpt-test"
                )
                .withBean(JdbcClient.class, () -> mock(JdbcClient.class))
                .withBean(
                        AiGenerationJobClaimRepository.class,
                        () -> mock(AiGenerationJobClaimRepository.class)
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasSingleBean(ProviderTransport.class);
                    assertThat(context).hasSingleBean(CoachingAiRuntime.class);
                });
    }

    @Test
    void enabledProviderFailsClosedWithoutApiKey() {
        runner.withPropertyValues(
                        "runningcity.coaching.worker.enabled=true",
                        "runningcity.coaching.provider.openai.enabled=true",
                        "runningcity.coaching.provider.openai.model=gpt-test"
                )
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasRootCauseMessage("OpenAI API key is required");
                });
    }

    @Test
    void startupFailureDoesNotExposeApiKey() {
        runner.withPropertyValues(
                        "runningcity.coaching.worker.enabled=true",
                        "runningcity.coaching.provider.openai.enabled=true",
                        "runningcity.coaching.provider.openai.api-key=" + SECRET_CANARY,
                        "runningcity.coaching.provider.openai.model="
                )
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(String.valueOf(context.getStartupFailure()))
                            .doesNotContain(SECRET_CANARY);
                });
    }
}
