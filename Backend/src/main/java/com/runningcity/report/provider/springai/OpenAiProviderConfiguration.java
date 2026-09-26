package com.runningcity.report.provider.springai;

import com.runningcity.report.coaching.config.CoachingWorkerProperties;
import com.runningcity.report.provider.gateway.ProviderTransport;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({
        OpenAiProviderProperties.class,
        CoachingWorkerProperties.class
})
@ConditionalOnProperty(
        name = {
                "runningcity.coaching.worker.enabled",
                "runningcity.coaching.provider.openai.enabled"
        },
        havingValue = "true"
)
public class OpenAiProviderConfiguration {
    @Bean(name = "openAiCoachingProviderTransport")
    ProviderTransport openAiCoachingProviderTransport(
            OpenAiProviderProperties provider,
            CoachingWorkerProperties worker
    ) {
        provider.validateEnabled();
        worker.validateWorker();
        return SpringAiSpikeTransport.openAi(
                provider.getApiKey(),
                provider.getModel(),
                worker.getProviderConnectTimeout(),
                worker.getProviderReadTimeout()
        );
    }
}
