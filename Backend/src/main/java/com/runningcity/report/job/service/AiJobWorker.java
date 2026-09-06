package com.runningcity.report.job.service;

import com.runningcity.report.job.config.AiRecoveryProperties;
import com.runningcity.report.job.domain.AiJobErrorCode;
import com.runningcity.report.job.domain.AiJobState;
import com.runningcity.report.job.port.AiModelFailure;
import com.runningcity.report.job.port.AiModelPort;
import com.runningcity.report.job.port.AiModelRequest;
import com.runningcity.report.job.port.AiModelResult;
import com.runningcity.report.job.port.AiPreparedCall;
import com.runningcity.report.job.port.AiProviderRequestAudit;
import com.runningcity.report.job.repository.AiGenerationJobClaimRepository;
import com.runningcity.report.job.repository.AiGenerationJobClaimRepository.ClaimedJob;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.FutureTask;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

public final class AiJobWorker {
    private static final String LEGACY_INPUT_KIND = "V1_REPORT_COMPAT";
    private static final String COACHING_INPUT_KIND = "RUN_COACHING_V1";
    private final String workerId;
    private final AiGenerationJobClaimRepository claimRepository;
    private final AiJobAttemptService attemptService;
    private final AiJobRetryPolicy retryPolicy;
    private final AiModelPort modelPort;
    private final Duration providerAttemptDeadline;
    private final Duration providerQueueStartWait;
    private final Duration leaseDuration;
    private final ClaimScope claimScope;
    private final Clock clock;
    private final ExecutorService callExecutor;

    public AiJobWorker(
            String workerId,
            AiGenerationJobClaimRepository claimRepository,
            AiJobAttemptService attemptService,
            AiJobRetryPolicy retryPolicy,
            AiModelPort modelPort,
            AiRecoveryProperties properties,
            Clock clock,
            ExecutorService callExecutor
    ) {
        this(
                workerId, claimRepository, attemptService, retryPolicy, modelPort,
                properties.getProviderTimeout(), properties.getLeaseDuration(),
                ClaimScope.ALL, clock, callExecutor
        );
    }

    public AiJobWorker(
            String workerId,
            AiGenerationJobClaimRepository claimRepository,
            AiJobAttemptService attemptService,
            AiJobRetryPolicy retryPolicy,
            AiModelPort modelPort,
            Duration providerAttemptDeadline,
            Duration leaseDuration,
            ClaimScope claimScope,
            Clock clock,
            ExecutorService callExecutor
    ) {
        this(
                workerId, claimRepository, attemptService, retryPolicy, modelPort,
                providerAttemptDeadline, Duration.ofSeconds(5), leaseDuration,
                claimScope, clock, callExecutor
        );
    }

    public AiJobWorker(
            String workerId,
            AiGenerationJobClaimRepository claimRepository,
            AiJobAttemptService attemptService,
            AiJobRetryPolicy retryPolicy,
            AiModelPort modelPort,
            Duration providerAttemptDeadline,
            Duration providerQueueStartWait,
            Duration leaseDuration,
            ClaimScope claimScope,
            Clock clock,
            ExecutorService callExecutor
    ) {
        this.workerId = workerId;
        this.claimRepository = claimRepository;
        this.attemptService = attemptService;
        this.retryPolicy = retryPolicy;
        this.modelPort = modelPort;
        this.providerAttemptDeadline = providerAttemptDeadline;
        this.providerQueueStartWait = providerQueueStartWait;
        this.leaseDuration = leaseDuration;
        this.claimScope = claimScope;
        this.clock = clock;
        this.callExecutor = callExecutor;
    }

    public RunOutcome runOne() {
        Instant claimedAt = clock.instant();
        Instant leaseExpiresAt = claimedAt.plus(leaseDuration);
        Optional<ClaimedJob> maybeClaim = switch (claimScope) {
            case ALL -> claimRepository.claimNext(workerId, claimedAt, leaseExpiresAt);
            case LEGACY -> claimRepository.claimNextLegacy(
                    workerId, claimedAt, leaseExpiresAt
            );
            case COACHING -> claimRepository.claimNextCoaching(
                    workerId, claimedAt, leaseExpiresAt
            );
        };
        if (maybeClaim.isEmpty()) {
            return RunOutcome.NO_JOB;
        }
        ClaimedJob claim = maybeClaim.get();
        if (!matchesJobType(claim)) {
            return finishBeforeProviderCall(claim, AiJobErrorCode.VALIDATION_DOMAIN);
        }
        AiModelRequest request = new AiModelRequest(
                claim.inputKind(), claim.schemaVersion(), claim.canonicalSha256(),
                claim.canonicalPayload(), claim.attemptNo()
        );
        AiPreparedCall prepared;
        AiProviderRequestAudit audit;
        try {
            prepared = modelPort.prepare(request);
            audit = prepared.audit().orElse(null);
        } catch (AiModelFailure failure) {
            return finishBeforeProviderCall(claim, failure.errorCode());
        }
        if (COACHING_INPUT_KIND.equals(claim.inputKind()) && audit == null) {
            return finishBeforeProviderCall(claim, AiJobErrorCode.VALIDATION_DOMAIN);
        }
        try {
            AiModelResult result = call(claim, prepared, audit);
            if (COACHING_INPUT_KIND.equals(claim.inputKind())) {
                if (result.coachingResult() == null) {
                    return finishFailure(claim, AiJobErrorCode.VALIDATION_DOMAIN);
                }
                AiJobState completed = attemptService.completeCoachingSuccess(
                        claim, workerId, result, clock.instant()
                );
                return completed == AiJobState.SUCCEEDED ? RunOutcome.SUCCEEDED : RunOutcome.FAILED_FINAL;
            }
            if (result.content() == null || result.content().isBlank()) {
                return finishFailure(claim, AiJobErrorCode.BLANK_RESPONSE);
            }
            AiJobState completed = attemptService.completeSuccess(
                    claim, workerId, result, clock.instant()
            );
            return completed == AiJobState.SUCCEEDED
                    ? RunOutcome.SUCCEEDED
                    : RunOutcome.FAILED_FINAL;
        } catch (ProviderAdmissionFailure failure) {
            return finishBeforeProviderCall(
                    claim, AiJobErrorCode.INFRASTRUCTURE_TEMPORARY
            );
        } catch (AiModelFailure failure) {
            return finishFailure(claim, failure.errorCode());
        }
    }

    private AiModelResult call(
            ClaimedJob claim,
            AiPreparedCall prepared,
            AiProviderRequestAudit audit
    ) {
        if (!LEGACY_INPUT_KIND.equals(claim.inputKind())
                && !COACHING_INPUT_KIND.equals(claim.inputKind())) {
            throw new AiModelFailure(AiModelFailure.Kind.PERMANENT);
        }
        ProviderCallGate gate = new ProviderCallGate();
        ProviderCallTask task = new ProviderCallTask(() -> {
            if (!gate.awaitAuthorization()) {
                throw new ProviderAdmissionFailure();
            }
            return prepared.execute(providerAttemptDeadline);
        });
        try {
            callExecutor.execute(task);
        } catch (RejectedExecutionException rejected) {
            task.cancelBeforeStart();
            throw new ProviderAdmissionFailure();
        }
        try {
            if (!task.awaitStart(providerQueueStartWait)
                    && task.cancelBeforeStart()) {
                throw new ProviderAdmissionFailure();
            }
            try {
                attemptService.markProviderCallStarted(
                        claim, workerId, clock.instant(), audit
                );
            } catch (RuntimeException auditFailure) {
                gate.abort();
                task.cancel(false);
                throw new ProviderAdmissionFailure();
            }
            gate.authorize();
            return task.get(providerAttemptDeadline.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException timeout) {
            task.cancel(true);
            throw new AiModelFailure(AiModelFailure.Kind.TIMEOUT);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AiModelFailure(AiModelFailure.Kind.TEMPORARY_INFRASTRUCTURE);
        } catch (ExecutionException execution) {
            if (execution.getCause() instanceof ProviderAdmissionFailure failure) {
                throw failure;
            }
            if (execution.getCause() instanceof AiModelFailure failure) {
                throw failure;
            }
            throw new AiModelFailure(AiModelFailure.Kind.TEMPORARY_INFRASTRUCTURE);
        }
    }

    private static final class ProviderCallGate {
        private static final int WAITING = 0;
        private static final int AUTHORIZED = 1;
        private static final int ABORTED = 2;
        private final AtomicInteger state = new AtomicInteger(WAITING);
        private final CountDownLatch decided = new CountDownLatch(1);

        private boolean awaitAuthorization() {
            try {
                decided.await();
                return state.get() == AUTHORIZED;
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return false;
            }
        }

        private void authorize() {
            if (!state.compareAndSet(WAITING, AUTHORIZED)) {
                throw new IllegalStateException("provider call authorization already decided");
            }
            decided.countDown();
        }

        private void abort() {
            if (state.compareAndSet(WAITING, ABORTED)) {
                decided.countDown();
            }
        }
    }

    private static final class ProviderCallTask extends FutureTask<AiModelResult> {
        private static final int QUEUED = 0;
        private static final int STARTED = 1;
        private static final int CANCELLED_BEFORE_START = 2;
        private final AtomicInteger startState = new AtomicInteger(QUEUED);
        private final CountDownLatch started = new CountDownLatch(1);

        private ProviderCallTask(java.util.concurrent.Callable<AiModelResult> call) {
            super(call);
        }

        @Override
        public void run() {
            if (!startState.compareAndSet(QUEUED, STARTED)) return;
            started.countDown();
            super.run();
        }

        private boolean awaitStart(Duration timeout) throws InterruptedException {
            return started.await(timeout.toNanos(), TimeUnit.NANOSECONDS);
        }

        private boolean cancelBeforeStart() {
            if (!startState.compareAndSet(QUEUED, CANCELLED_BEFORE_START)) {
                return false;
            }
            super.cancel(false);
            return true;
        }
    }

    private static final class ProviderAdmissionFailure extends RuntimeException {
        private ProviderAdmissionFailure() {
            super("provider admission failed", null, false, false);
        }
    }

    private boolean matchesJobType(ClaimedJob claim) {
        return (LEGACY_INPUT_KIND.equals(claim.inputKind())
                && "RUN_REPORT_COMPAT".equals(claim.jobType()))
                || (COACHING_INPUT_KIND.equals(claim.inputKind())
                && "RUN_COACHING_V1".equals(claim.jobType()));
    }

    private RunOutcome finishFailure(ClaimedJob claim, AiJobErrorCode error) {
        AiJobRetryPolicy.Decision decision = retryPolicy.classify(
                error, claim.attemptNo(), claim.maxAttempts(), clock.instant()
        );
        attemptService.completeFailure(claim, workerId, decision, clock.instant());
        return decision.state() == AiJobState.FAILED_RETRYABLE
                ? RunOutcome.FAILED_RETRYABLE
                : RunOutcome.FAILED_FINAL;
    }

    private RunOutcome finishBeforeProviderCall(ClaimedJob claim, AiJobErrorCode error) {
        AiJobRetryPolicy.Decision decision = retryPolicy.classify(
                error, claim.attemptNo(), claim.maxAttempts(), clock.instant()
        );
        attemptService.completeBeforeProviderCallFailure(claim, workerId, decision, clock.instant());
        return decision.state() == AiJobState.FAILED_RETRYABLE
                ? RunOutcome.FAILED_RETRYABLE : RunOutcome.FAILED_FINAL;
    }

    public enum RunOutcome {
        NO_JOB,
        FAILED_RETRYABLE,
        FAILED_FINAL,
        SUCCEEDED
    }

    public enum ClaimScope {
        ALL,
        LEGACY,
        COACHING
    }
}
