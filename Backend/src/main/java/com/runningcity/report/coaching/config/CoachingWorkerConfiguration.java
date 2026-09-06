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
import java.util.concurrent.Executors;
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
    ExecutorService coachingProviderCallExecutor(CoachingWorkerProperties properties) {
        properties.validateWorker();
        int concurrency = properties.getProviderConcurrency();
        ThreadPoolExecutor executor = new ThreadPoolExecutor(
                concurrency, concurrency, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(concurrency),
                new ThreadPoolExecutor.AbortPolicy()
        );
        executor.prestartAllCoreThreads();
        return executor;
    }

    @Bean(name = "coachingDispatchCoordinatorExecutor", destroyMethod = "shutdownNow")
    @ConditionalOnProperty(
            prefix = "runningcity.coaching.worker",
            name = "enabled",
            havingValue = "true"
    )
    ExecutorService coachingDispatchCoordinatorExecutor() {
        return Executors.newSingleThreadExecutor();
    }

    @Bean(name = "coachingDispatchWorkerExecutor", destroyMethod = "shutdownNow")
    @ConditionalOnProperty(
            prefix = "runningcity.coaching.worker",
            name = "enabled",
            havingValue = "true"
    )
    ExecutorService coachingDispatchWorkerExecutor(CoachingWorkerProperties properties) {
        properties.validateWorker();
        return Executors.newFixedThreadPool(properties.getProviderConcurrency());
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
                properties.getProviderQueueStartWait(), properties.getLeaseDuration(),
                AiJobWorker.ClaimScope.COACHING, clock, callExecutor
        );
    }

    @Bean(name = "coachingJobDispatcher")
    @ConditionalOnProperty(
            prefix = "runningcity.coaching.worker",
            name = "enabled",
            havingValue = "true"
    )
    CoachingJobDispatcher coachingJobDispatcher(
            @Qualifier("coachingAiJobRecoveryScheduler")
            AiJobRecoveryScheduler recovery,
            @Qualifier("coachingAiJobWorker") AiJobWorker worker,
            CoachingWorkerProperties properties,
            Clock clock,
            @Qualifier("coachingDispatchCoordinatorExecutor")
            ExecutorService coordinatorExecutor,
            @Qualifier("coachingDispatchWorkerExecutor")
            ExecutorService workerExecutor
    ) {
        return new CoachingJobDispatcher(
                recovery, worker, properties, clock,
                coordinatorExecutor, workerExecutor
        );
    }

    @Bean(name = "coachingAiRuntime")
    @ConditionalOnProperty(
            prefix = "runningcity.coaching.worker",
            name = "enabled",
            havingValue = "true"
    )
    CoachingAiRuntime coachingAiRuntime(CoachingJobDispatcher dispatcher) {
        return new CoachingAiRuntime(dispatcher);
    }
}
