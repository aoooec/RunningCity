package com.runningcity.report.job.config;

import com.runningcity.report.job.input.V1ReportCompatInputFactory;
import com.runningcity.report.job.port.AiModelPort;
import com.runningcity.report.job.service.AiJobCreationService;
import com.runningcity.report.job.service.AiJobQueryService;
import com.runningcity.report.service.AiGenerationModeRouter;
import com.runningcity.report.service.AiReportService;
import com.runningcity.report.service.LegacyAiGenerationModeRouter;
import com.runningcity.report.service.RecoveryAiGenerationModeRouter;
import com.runningcity.run.port.RunCompletionJobPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.simple.JdbcClient;

@Configuration
@EnableConfigurationProperties(AiRecoveryProperties.class)
public class AiRecoveryConfiguration {
    @Bean
    @ConditionalOnProperty(
            prefix = "runningcity.ai.recovery",
            name = "mode",
            havingValue = "LEGACY",
            matchIfMissing = true
    )
    RunCompletionJobPort legacyCompletionJobPort() {
        return sessionId -> {
            // Explicit no-op: legacy controllers own generation in LEGACY mode.
        };
    }

    @Bean
    @ConditionalOnProperty(
            prefix = "runningcity.ai.recovery",
            name = "mode",
            havingValue = "RECOVERY_CONTRACT"
    )
    RunCompletionJobPort recoveryCompletionJobPort(
            JdbcClient jdbcClient,
            AiRecoveryProperties properties
    ) {
        Integer maxAttempts = properties.getMaxAttempts();
        if (maxAttempts == null || maxAttempts < 1 || maxAttempts > 10) {
            throw new IllegalStateException(
                    "RECOVERY_CONTRACT requires max-attempts between 1 and 10"
            );
        }
        return new AiJobCreationService(
                jdbcClient,
                new V1ReportCompatInputFactory(),
                maxAttempts
        );
    }

    @Bean
    @ConditionalOnProperty(
            prefix = "runningcity.ai.recovery",
            name = "mode",
            havingValue = "RECOVERY_CONTRACT"
    )
    AiRecoveryProviderGuard aiRecoveryProviderGuard(
            ObjectProvider<AiModelPort> ports,
            AiRecoveryProperties properties
    ) {
        return new AiRecoveryProviderGuard(ports.orderedStream().toList(), properties);
    }

    @Bean
    @ConditionalOnProperty(
            prefix = "runningcity.ai.recovery",
            name = "mode",
            havingValue = "LEGACY",
            matchIfMissing = true
    )
    AiGenerationModeRouter legacyAiGenerationModeRouter(
            AiReportService legacyService
    ) {
        return new LegacyAiGenerationModeRouter(legacyService);
    }

    @Bean
    @ConditionalOnProperty(
            prefix = "runningcity.ai.recovery",
            name = "mode",
            havingValue = "RECOVERY_CONTRACT"
    )
    AiGenerationModeRouter recoveryAiGenerationModeRouter(
            AiJobQueryService queryService
    ) {
        return new RecoveryAiGenerationModeRouter(queryService);
    }
}
