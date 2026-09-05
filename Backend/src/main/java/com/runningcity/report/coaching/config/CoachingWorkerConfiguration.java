package com.runningcity.report.coaching.config;

import com.runningcity.report.coaching.provider.CoachingProviderRequestProjector;
import com.runningcity.report.job.port.AiModelPort;
import com.runningcity.report.job.port.CanonicalRunCoachingInputResolver;
import com.runningcity.report.job.port.RunCoachingGatewayModelPort;
import com.runningcity.report.job.repository.AiGenerationJobClaimRepository;
import com.runningcity.report.job.service.AiJobAttemptService;
import com.runningcity.report.job.service.AiJobRecoveryScheduler;
import com.runningcity.report.job.service.AiJobRetryPolicy;
import com.runningcity.report.job.service.AiJobWorker;
import com.runningcity.report.provider.gateway.ProviderCoachingGateway;
import com.runningcity.report.provider.gateway.ProviderTransport;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;
import java.util.List;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(CoachingWorkerProperties.class)
@EnableScheduling
public class CoachingWorkerConfiguration {
    @Bean(name = "coachingWorkerClock")
    @ConditionalOnMissingBean(Clock.class)
    @ConditionalOnProperty(
            prefix = "runningcity.coaching.worker",
            name = "enabled",
            havingValue = "true"
    )
    Clock coachingWorkerClock() {
        return Clock.systemUTC();
    }

    @Bean(name = "coachingProviderCallExecutor", destroyMethod = "shutdownNow")
    @ConditionalOnProperty(
            prefix = "runningcity.coaching.worker",
            name = "enabled",
            havingValue = "true"
    )
    ExecutorService coachingProviderCallExecutor() {
        return new ThreadPoolExecutor(
                1, 1, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(1), new ThreadPoolExecutor.AbortPolicy()
        );
    }

    @Bean(name = "coachingAiJobAttemptService")
    @ConditionalOnProperty(
            prefix = "runningcity.coaching.worker",
            name = "enabled",
            havingValue = "true"
    )
    AiJobAttemptService coachingAiJobAttemptService(JdbcClient jdbcClient) {
        return new AiJobAttemptService(jdbcClient);
    }

    @Bean(name = "coachingAiJobRetryPolicy")
    @ConditionalOnProperty(
            prefix = "runningcity.coaching.worker",
            name = "enabled",
            havingValue = "true"
    )
    AiJobRetryPolicy coachingAiJobRetryPolicy(CoachingWorkerProperties properties) {
        properties.validateWorker();
        return new AiJobRetryPolicy(properties.getBackoff());
    }

    @Bean(name = "coachingAiJobRecoveryScheduler")
    @ConditionalOnProperty(
            prefix = "runningcity.coaching.worker",
            name = "enabled",
            havingValue = "true"
    )
    AiJobRecoveryScheduler coachingAiJobRecoveryScheduler(JdbcClient jdbcClient) {
        return new AiJobRecoveryScheduler(jdbcClient);
    }

    @Bean(name = "coachingAiJobWorker")
    @ConditionalOnProperty(
            prefix = "runningcity.coaching.worker",
            name = "enabled",
            havingValue = "true"
    )
    AiJobWorker coachingAiJobWorker(
            AiGenerationJobClaimRepository claimRepository,
            @Qualifier("coachingAiJobAttemptService") AiJobAttemptService attemptService,
            @Qualifier("coachingAiJobRetryPolicy") AiJobRetryPolicy retryPolicy,
            ObjectProvider<ProviderTransport> transports,
            CoachingWorkerProperties properties,
            Clock clock,
            @Qualifier("coachingProviderCallExecutor") ExecutorService callExecutor
    ) {
        properties.validateWorker();
        List<ProviderTransport> candidates = transports.orderedStream().toList();
        if (candidates.size() != 1) {
            throw new IllegalStateException(
                    "enabled coaching worker requires exactly one ProviderTransport"
            );
        }
        AiModelPort modelPort = new RunCoachingGatewayModelPort(
                new CanonicalRunCoachingInputResolver(),
                new CoachingProviderRequestProjector(),
                new ProviderCoachingGateway(candidates.getFirst())
        );
        return new AiJobWorker(
                properties.getWorkerId(), claimRepository, attemptService,
                retryPolicy, modelPort, properties.getProviderAttemptDeadline(),
                properties.getLeaseDuration(), AiJobWorker.ClaimScope.COACHING,
                clock, callExecutor
        );
    }

    @Bean(name = "coachingAiRuntime")
    @ConditionalOnProperty(
            prefix = "runningcity.coaching.worker",
            name = "enabled",
            havingValue = "true"
    )
    CoachingAiRuntime coachingAiRuntime(
            @Qualifier("coachingAiJobRecoveryScheduler")
            AiJobRecoveryScheduler scheduler,
            @Qualifier("coachingAiJobWorker") AiJobWorker worker,
            Clock clock
    ) {
        return new CoachingAiRuntime(scheduler, worker, clock);
    }
}
