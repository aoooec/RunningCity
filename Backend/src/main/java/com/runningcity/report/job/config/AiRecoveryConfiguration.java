package com.runningcity.report.job.config;

import com.runningcity.report.job.input.V1ReportCompatInputFactory;
import com.runningcity.report.coaching.activation.CoachingSessionLaneService;
import com.runningcity.report.job.port.AiModelPort;
import com.runningcity.report.job.service.AiJobCreationService;
import com.runningcity.report.job.service.AiJobAttemptService;
import com.runningcity.report.job.service.AiJobQueryService;
import com.runningcity.report.job.service.AiJobRecoveryScheduler;
import com.runningcity.report.job.service.AiJobRetryPolicy;
import com.runningcity.report.job.service.AiJobWorker;
import com.runningcity.report.job.service.AiRecoveryRuntime;
import com.runningcity.report.job.repository.AiGenerationJobClaimRepository;
import com.runningcity.report.service.AiGenerationModeRouter;
import com.runningcity.report.service.AiReportService;
import com.runningcity.report.service.LegacyAiGenerationModeRouter;
import com.runningcity.report.service.RecoveryAiGenerationModeRouter;
import com.runningcity.run.port.RunCompletionJobPort;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@Configuration
@EnableConfigurationProperties(AiRecoveryProperties.class)
@EnableScheduling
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
            AiRecoveryProperties properties,
            CoachingSessionLaneService laneService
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
                maxAttempts,
                laneService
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
            AiReportService legacyService,
            CoachingSessionLaneService laneService
    ) {
        return new LegacyAiGenerationModeRouter(legacyService, laneService);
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

    @Bean
    @ConditionalOnMissingBean(Clock.class)
    @ConditionalOnProperty(
            prefix = "runningcity.ai.recovery", name = "mode",
            havingValue = "RECOVERY_CONTRACT"
    )
    Clock aiRecoveryClock() {
        return Clock.systemUTC();
    }

    @Bean(name = "aiProviderCallExecutor", destroyMethod = "shutdownNow")
    @ConditionalOnProperty(
            prefix = "runningcity.ai.recovery", name = "mode",
            havingValue = "RECOVERY_CONTRACT"
    )
    ExecutorService aiProviderCallExecutor() {
        return new ThreadPoolExecutor(
                1, 1, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(1), new ThreadPoolExecutor.AbortPolicy()
        );
    }

    @Bean
    @ConditionalOnProperty(
            prefix = "runningcity.ai.recovery", name = "mode",
            havingValue = "RECOVERY_CONTRACT"
    )
    AiJobAttemptService aiJobAttemptService(JdbcClient jdbcClient) {
        return new AiJobAttemptService(jdbcClient);
    }

    @Bean
    @ConditionalOnProperty(
            prefix = "runningcity.ai.recovery", name = "mode",
            havingValue = "RECOVERY_CONTRACT"
    )
    AiJobRetryPolicy aiJobRetryPolicy(AiRecoveryProperties properties) {
        return new AiJobRetryPolicy(properties);
    }

    @Bean
    @ConditionalOnProperty(
            prefix = "runningcity.ai.recovery", name = "mode",
            havingValue = "RECOVERY_CONTRACT"
    )
    AiJobRecoveryScheduler aiJobRecoveryScheduler(JdbcClient jdbcClient) {
        return new AiJobRecoveryScheduler(jdbcClient);
    }

    @Bean
    @ConditionalOnProperty(
            prefix = "runningcity.ai.recovery", name = "mode",
            havingValue = "RECOVERY_CONTRACT"
    )
    AiJobWorker aiJobWorker(
            AiGenerationJobClaimRepository claimRepository,
            @Qualifier("aiJobAttemptService") AiJobAttemptService attemptService,
            @Qualifier("aiJobRetryPolicy") AiJobRetryPolicy retryPolicy,
            AiModelPort modelPort,
            AiRecoveryProperties properties,
            Clock clock,
            @Qualifier("aiProviderCallExecutor") ExecutorService callExecutor
    ) {
        return new AiJobWorker(
                properties.getWorkerId(), claimRepository, attemptService,
                retryPolicy, modelPort, properties.getProviderTimeout(),
                properties.getLeaseDuration(), AiJobWorker.ClaimScope.LEGACY,
                clock, callExecutor
        );
    }

    @Bean
    @ConditionalOnProperty(
            prefix = "runningcity.ai.recovery", name = "mode",
            havingValue = "RECOVERY_CONTRACT"
    )
    AiRecoveryRuntime aiRecoveryRuntime(
            @Qualifier("aiJobRecoveryScheduler") AiJobRecoveryScheduler scheduler,
            @Qualifier("aiJobWorker") AiJobWorker worker,
            Clock clock
    ) {
        return new AiRecoveryRuntime(scheduler, worker, clock);
    }
}
