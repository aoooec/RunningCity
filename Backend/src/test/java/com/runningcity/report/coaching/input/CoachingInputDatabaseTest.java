package com.runningcity.report.coaching.input;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.runningcity.global.exception.BaseException;
import com.runningcity.global.exception.CommonExceptionHandler;
import com.runningcity.global.response.CommonResponseCode;
import com.runningcity.auth.security.CurrentUser;
import com.runningcity.report.dto.ReportDetailResponse;
import com.runningcity.report.repository.ReportCoachingProjectionRepository;
import com.runningcity.report.service.AiGenerationModeRouter;
import com.runningcity.report.coaching.readiness.CoachingReadinessActivator;
import com.runningcity.report.coaching.activation.CoachingSessionLaneRepository;
import com.runningcity.report.coaching.activation.CoachingSessionLaneService;
import com.runningcity.report.coaching.config.CoachingWorkerProperties;
import com.runningcity.report.coaching.config.CoachingJobDispatcher;
import com.runningcity.report.coaching.config.CoachingJobReadyWakeListener;
import com.runningcity.report.coaching.readiness.CoachingReadinessRepository;
import com.runningcity.report.coaching.readiness.CoachingReadinessSourceSet;
import com.runningcity.report.coaching.status.CoachingStatusRepository;
import com.runningcity.report.coaching.status.CoachingStatusResponse;
import com.runningcity.report.coaching.status.CoachingStatusService;
import com.runningcity.report.coaching.decision.CoachingDecisionResponseCode;
import com.runningcity.report.coaching.decision.CoachingProposalDecisionRepository;
import com.runningcity.report.coaching.decision.CoachingProposalDecisionRequest;
import com.runningcity.report.coaching.decision.CoachingProposalDecisionService;
import com.runningcity.report.coaching.decision.CoachingProposalDecisionType;
import com.runningcity.report.coaching.decision.ReportOnlyMaintainRepository;
import com.runningcity.report.coaching.decision.ReportOnlyMaintainService;
import com.runningcity.report.coaching.result.CoachingResultRepository;
import com.runningcity.report.coaching.result.CoachingResultSeenRepository;
import com.runningcity.report.coaching.result.CoachingResultSeenService;
import com.runningcity.report.coaching.result.CoachingResultService;
import com.runningcity.report.coaching.envelope.DistanceEnvelopeResult;
import com.runningcity.report.coaching.evaluation.MissionEvaluationRepository;
import com.runningcity.report.coaching.evaluation.MissionEvaluationService;
import com.runningcity.report.coaching.evaluation.MissionEvaluationAfterSnapshotAdapter;
import com.runningcity.report.coaching.output.RunCoachingOutputV1;
import com.runningcity.report.coaching.output.ValidatedCoachingOutputV1;
import com.runningcity.report.job.port.AiModelResult;
import com.runningcity.report.job.port.AiModelPort;
import com.runningcity.report.job.port.AiModelTypeRouter;
import com.runningcity.report.job.port.CanonicalRunCoachingInputResolver;
import com.runningcity.report.job.port.RunCoachingGatewayModelPort;
import com.runningcity.report.job.port.AiProviderRequestAudit;
import com.runningcity.report.job.repository.AiGenerationJobClaimRepository;
import com.runningcity.report.job.service.AiJobAttemptService;
import com.runningcity.report.job.service.CoachingGenerationJobCreationService;
import com.runningcity.report.provider.gateway.ProviderCoachingResult;
import com.runningcity.report.provider.gateway.ProviderResponseMetadata;
import com.runningcity.report.provider.gateway.ProviderCoachingGateway;
import com.runningcity.report.provider.gateway.ProviderTransportResult;
import com.runningcity.report.provider.gateway.ProviderCallException;
import com.runningcity.report.provider.ProviderFailure;
import com.runningcity.report.provider.ProviderFailureCode;
import com.runningcity.report.provider.RetryAfterObservation;
import com.runningcity.run.analysis.distance.DistanceSnapshotAfterCommitAdapter;
import com.runningcity.run.analysis.distance.DistanceSnapshotMaterializer;
import com.runningcity.run.analysis.distance.DistanceSnapshotRepository;
import com.runningcity.run.controller.RunController;
import com.runningcity.run.repository.RunNativeRepository;
import com.runningcity.run.reflection.repository.JdbcRunReflectionRepository;
import com.runningcity.run.reflection.service.ReflectionWaitStartAdapter;
import com.runningcity.run.reflection.service.ReflectionWaitStarter;
import com.runningcity.run.service.RunService;
import com.runningcity.report.coaching.provider.CoachingProviderRequestProjector;
import com.runningcity.report.job.config.AiRecoveryProperties;
import com.runningcity.report.job.service.AiJobRetryPolicy;
import com.runningcity.report.job.service.AiJobWorker;
import com.runningcity.report.job.service.AiJobRecoveryScheduler;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import javax.sql.DataSource;
import java.time.Instant;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.AbstractExecutorService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class CoachingInputDatabaseTest {

    @Test
    void providerAuditConstraintPreservesHistoricalAndCurrentPromptVersions() {
        try (Fixture fixture = fixture()) {
            String definition = fixture.jdbc.sql("""
                    SELECT pg_get_constraintdef(oid)
                    FROM pg_constraint
                    WHERE conname = 'ai_generation_attempt_provider_audit_chk'
                    """).query(String.class).single();

            for (String promptVersion : List.of(
                    "RUN_COACHING_PROMPT_V1",
                    "RUN_COACHING_PROMPT_V2",
                    "RUN_COACHING_PROMPT_V3",
                    "RUN_COACHING_PROMPT_V4",
                    "RUN_COACHING_PROMPT_V5"
            )) {
                assertTrue(definition.contains(promptVersion));
            }
        }
    }

    @Test
    void committedJobCreationImmediatelySignalsDispatcher() {
        try (Fixture fixture = fixture()) {
            long owner = fixture.user();
            SourceSet source = fixture.currentWithAnchor(owner, 5_000L, 4_800L);

            fixture.context.getBean(CoachingGenerationJobCreationService.class)
                    .processSourceSet(source.sourceSetId());

            verify(fixture.dispatcher).wake();
        }
    }

    @Test
    void emptyGpsPhoneFinishFlowsFromHttpToMissingEvaluationAndPublicReport()
            throws Exception {
        try (Fixture fixture = fixture()) {
            long owner = fixture.user();
            SourceSet seed = fixture.currentWithoutAnchor(owner, 4_800L);
            long seedInput = fixture.freezer.freezeIfReady(seed.sourceSetId()).orElseThrow();
            long mission = fixture.activeMission(
                    owner, seed.currentSessionId(), seedInput, 5_000L
            );
            long session = fixture.unfinishedBoundRun(owner, mission);

            fixture.finishEmptyGpsThroughHttp(owner, session);

            assertEquals(0L, fixture.countForSession("gps_points", session));
            assertEquals(0L, fixture.countForSession("run_route", session));
            assertEquals("MISSING", fixture.scalarString("""
                    SELECT status FROM run_distance_analysis_snapshot
                    WHERE source_session_id=:session
                    """, session));
            assertEquals("SOURCE_MISSING", fixture.scalarString("""
                    SELECT reason FROM run_distance_analysis_snapshot
                    WHERE source_session_id=:session
                    """, session));
            assertEquals("UNVERIFIABLE", fixture.scalarString("""
                    SELECT outcome FROM run_coaching_mission_evaluation
                    WHERE session_id=:session
                    """, session));
            assertEquals("DISTANCE_MISSING", fixture.scalarString("""
                    SELECT outcome_reason FROM run_coaching_mission_evaluation
                    WHERE session_id=:session
                    """, session));
            assertEquals("ACTIVE", fixture.scalarString("""
                    SELECT status FROM run_coaching_mission WHERE mission_id=:session
                    """, mission));

            ReportDetailResponse.CoachingEvaluation evaluation =
                    new ReportCoachingProjectionRepository(fixture.jdbc)
                            .findDetail(owner, session);
            assertEquals("EVALUATED", evaluation.state());
            assertEquals("UNVERIFIABLE", evaluation.outcome());
            assertEquals("DISTANCE_MISSING", evaluation.reason());
            assertEquals("MISSION_REMAINS_ACTIVE", evaluation.completionStatus());
            assertTrue(fixture.summaryGpsDerivedValuesAreNull(session));
            assertEquals(60, fixture.duration(session));
        }
    }

    @Test
    void concurrentMetFactsPersistTwiceButCompleteMissionAndActionSourceOnce()
            throws Exception {
        try (Fixture fixture = fixture();
             ExecutorService executor = Executors.newFixedThreadPool(2)) {
            long owner = fixture.user();
            SourceSet seed = fixture.currentWithoutAnchor(owner, 4_800L);
            long seedInput = fixture.freezer.freezeIfReady(seed.sourceSetId()).orElseThrow();
            long mission = fixture.activeMission(
                    owner, seed.currentSessionId(), seedInput, 5_000L
            );
            Run first = fixture.boundRun(owner, 5_000L, mission);
            Run second = fixture.boundRun(owner, 5_200L, mission);
            MissionEvaluationService evaluations =
                    fixture.context.getBean(MissionEvaluationService.class);
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);

            Future<MissionEvaluationRepository.Stored> one = executor.submit(() -> {
                ready.countDown(); fixture.await(start);
                return evaluations.evaluate(first.sessionId()).orElseThrow();
            });
            Future<MissionEvaluationRepository.Stored> two = executor.submit(() -> {
                ready.countDown(); fixture.await(start);
                return evaluations.evaluate(second.sessionId()).orElseThrow();
            });
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            MissionEvaluationRepository.Stored firstResult = one.get(10, TimeUnit.SECONDS);
            MissionEvaluationRepository.Stored secondResult = two.get(10, TimeUnit.SECONDS);

            assertEquals("MET", firstResult.outcome().name());
            assertEquals("MET", secondResult.outcome().name());
            assertEquals(1, (firstResult.completionApplied() ? 1 : 0)
                    + (secondResult.completionApplied() ? 1 : 0));
            assertEquals(1L, fixture.jdbc.sql("""
                    SELECT count(*) FROM run_coaching_mission_evaluation
                    WHERE mission_id=:mission AND completion_applied
                    """).param("mission", mission).query(Long.class).single());

            long firstInput = fixture.freezer.freezeIfReady(
                    fixture.activator.activateIfReady(first.sessionId())
                            .orElseThrow().sourceSetId()
            ).orElseThrow();
            long secondInput = fixture.freezer.freezeIfReady(
                    fixture.activator.activateIfReady(second.sessionId())
                            .orElseThrow().sourceSetId()
            ).orElseThrow();
            assertEquals(2, fixture.inputSchema(firstInput));
            assertEquals(2, fixture.inputSchema(secondInput));
            assertEquals(2L, fixture.jdbc.sql("""
                    SELECT count(*) FROM ai_generation_input
                    WHERE input_id IN (:one,:two)
                      AND prior_evaluation_state='EVALUATED'
                      AND prior_evaluation_outcome='MET'
                    """).param("one", firstInput).param("two", secondInput)
                    .query(Long.class).single());
            assertEquals(1L, fixture.jdbc.sql("""
                    SELECT count(*) FROM run_coaching_input_mission_source
                    WHERE input_id IN (:one,:two)
                    """).param("one", firstInput).param("two", secondInput)
                    .query(Long.class).single());
        }
    }

    @Test
    void freezeIsConcurrentOwnerScopedAndRetainsOnlyFrozenEvidence() throws Exception {
        try (Fixture fixture = fixture();
             ExecutorService executor = Executors.newFixedThreadPool(2)) {
            long owner = fixture.user();
            SourceSet source = fixture.currentWithAnchor(owner, 5_000L, 4_800L);
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);

            Future<?> direct = executor.submit(() -> {
                ready.countDown();
                fixture.await(start);
                fixture.context.getBean(CoachingGenerationJobCreationService.class)
                        .processSourceSet(source.sourceSetId());
            });
            Future<?> reconciled = executor.submit(() -> {
                ready.countDown();
                fixture.await(start);
                fixture.reconciler.reconcileOne();
            });
            assertTrue(ready.await(2, TimeUnit.SECONDS));
            start.countDown();
            direct.get(5, TimeUnit.SECONDS);
            reconciled.get(5, TimeUnit.SECONDS);

            assertEquals(1L, fixture.inputCount(source.currentSessionId()));
            assertEquals(1L, fixture.jdbc.sql("""
                    SELECT count(*) FROM ai_generation_job
                    WHERE session_id = :session AND job_type = 'RUN_COACHING_V1'
                    """).param("session", source.currentSessionId())
                    .query(Long.class).single());
            assertEquals("SELECTED", fixture.anchorState(source.currentSessionId()));
            assertEquals(4_800L, fixture.anchorMetres(source.currentSessionId()));
            assertTrue(fixture.payloadTextMatchesJson(source.currentSessionId()));
            assertEquals(
                    fixture.canonicalHash(source.currentSessionId()),
                    sha256(fixture.canonicalText(source.currentSessionId()))
            );

            assertThrows(DataAccessException.class,
                    () -> fixture.deleteSnapshot(source.anchorSnapshotId()));
            assertThrows(DataAccessException.class,
                    () -> fixture.mutateInput(source.currentSessionId()));

            fixture.deleteSession(source.currentSessionId());
            assertEquals(0L, fixture.inputCount(source.currentSessionId()));
            fixture.deleteSnapshot(source.anchorSnapshotId());
        }
    }

    @Test
    void unselectedLegacySourceNeverCreatesCoachingJob() {
        try (Fixture fixture = fixture()) {
            long owner = fixture.user();
            SourceSet source = fixture.legacyCurrent(owner, 5_000L);

            var result = fixture.context.getBean(CoachingGenerationJobCreationService.class)
                    .processSourceSet(source.sourceSetId());

            assertEquals(
                    CoachingGenerationJobCreationService.Outcome.INPUT_FROZEN,
                    result.outcome()
            );
            assertEquals(1L, fixture.inputCount(source.currentSessionId()));
            assertEquals(0L, fixture.jdbc.sql("""
                    SELECT count(*) FROM ai_generation_job
                    WHERE session_id = :session AND job_type = 'RUN_COACHING_V1'
                    """).param("session", source.currentSessionId())
                    .query(Long.class).single());
        }
    }

    @Test
    void v10RejectsNullAndMismatchedPayloadOrRelationalEvidence() {
        try (Fixture fixture = fixture()) {
            long owner = fixture.user();
            SourceSet source = fixture.currentWithAnchor(owner, 5_000L, 4_800L);
            fixture.freezer.freezeIfReady(source.sourceSetId()).orElseThrow();
            fixture.copyFrozenInput(source.currentSessionId());

            fixture.assertCandidateRejected("UPDATE coaching_input_candidate "
                    + "SET current_distance_metres = current_distance_metres + 1");
            fixture.assertCandidateRejected("UPDATE coaching_input_candidate SET "
                    + "canonical_payload = jsonb_set(canonical_payload, "
                    + "'{current,distance_status}', 'null'::jsonb), "
                    + "canonical_payload_text = jsonb_set(canonical_payload, "
                    + "'{current,distance_status}', 'null'::jsonb)::text");
            fixture.assertCandidateRejected("UPDATE coaching_input_candidate SET "
                    + "canonical_payload = jsonb_set(canonical_payload, "
                    + "'{envelope,policy_version}', 'null'::jsonb), "
                    + "canonical_payload_text = jsonb_set(canonical_payload, "
                    + "'{envelope,policy_version}', 'null'::jsonb)::text");
            fixture.assertCandidateRejected("UPDATE coaching_input_candidate "
                    + "SET current_distance_status = NULL");
            fixture.assertCandidateRejected("UPDATE coaching_input_candidate "
                    + "SET prior_anchor_distance_metres = prior_anchor_distance_metres + 100");

            assertEquals(1L, fixture.inputCount(source.currentSessionId()));
        }
    }

    @Test
    void anotherOwnersAnchorCannotBecomeTheCurrentOwnersBaseline() {
        try (Fixture fixture = fixture()) {
            long ownerWithAnchor = fixture.user();
            fixture.currentWithAnchor(ownerWithAnchor, 5_000L, 4_800L);
            long ownerWithoutAnchor = fixture.user();
            SourceSet source = fixture.currentWithoutAnchor(ownerWithoutAnchor, 5_000L);

            fixture.freezer.freezeIfReady(source.sourceSetId()).orElseThrow();

            assertEquals("NONE_IN_WINDOW", fixture.anchorState(source.currentSessionId()));
            assertNull(fixture.anchorMetres(source.currentSessionId()));
        }
    }

    @Test
    void coachingCompletionPersistsStructuredReportOnlyResultWithoutLegacyReport() {
        try (Fixture fixture = fixture()) {
            fixture.jdbc.sql("""
                    UPDATE ai_generation_job
                    SET state = 'FAILED_FINAL', last_error_code = 'INPUT_INVALID',
                        completed_at = CURRENT_TIMESTAMP, next_attempt_at = NULL,
                        lease_owner = NULL, lease_expires_at = NULL
                    WHERE state IN ('PENDING', 'FAILED_RETRYABLE', 'PROCESSING')
                    """).update();
            long owner = fixture.user();
            SourceSet source = fixture.currentWithAnchor(owner, 5_000L, 4_800L);
            long inputId = fixture.freezer.freezeIfReady(source.sourceSetId()).orElseThrow();
            long jobId = fixture.jdbc.sql("""
                    INSERT INTO ai_generation_job (
                        user_id, session_id, input_id, job_type, state, max_attempts
                    ) VALUES (:owner, :session, :input, 'RUN_COACHING_V1', 'PENDING', 1)
                    RETURNING job_id
                    """).param("owner", owner).param("session", source.currentSessionId())
                    .param("input", inputId).query(Long.class).single();

            AiGenerationJobClaimRepository claims = new AiGenerationJobClaimRepository(fixture.jdbc);
            Instant now = Instant.parse("2026-09-05T00:00:00Z");
            var claim = claims.claimNext("coaching-db", now, now.plusSeconds(30)).orElseThrow();
            assertEquals(jobId, claim.jobId());
            AiJobAttemptService attempts = new AiJobAttemptService(fixture.jdbc);
            attempts.markProviderCallStarted(claim, "coaching-db", now,
                    new AiProviderRequestAudit("1", "RUN_COACHING_PROMPT_V1", "b".repeat(64)));

            RunCoachingOutputV1 output = new RunCoachingOutputV1(
                    RunCoachingOutputV1.OUTPUT_KIND, RunCoachingOutputV1.SCHEMA_VERSION,
                    RunCoachingOutputV1.ResultKind.REPORT_ONLY,
                    new RunCoachingOutputV1.Report("요약", List.of(
                            RunCoachingOutputV1.EvidenceRef.CURRENT_DISTANCE_OUTCOME
                    )),
                    null
            );
            AiModelResult result = AiModelResult.coaching("test-model",
                    new ProviderCoachingResult(
                            new ValidatedCoachingOutputV1(output,
                                    DistanceEnvelopeResult.NoProposalReason.DISTANCE_MISSING),
                            new ProviderResponseMetadata(
                                    "test-model", null, 2L, 3L, 5L, 7L
                            )
                    ));

            assertEquals("SUCCEEDED", attempts.completeCoachingSuccess(
                    claim, "coaching-db", result, now.plusSeconds(1)
            ).name());
            assertEquals("SUCCEEDED", fixture.jdbc.sql("""
                    SELECT state FROM ai_generation_job WHERE job_id = :jobId
                    """).param("jobId", jobId).query(String.class).single());
            assertEquals("SUCCEEDED", fixture.jdbc.sql("""
                    SELECT outcome FROM ai_generation_attempt WHERE job_id = :jobId
                    """).param("jobId", jobId).query(String.class).single());
            assertEquals("REPORT_ONLY", fixture.jdbc.sql("""
                    SELECT result_kind FROM run_coaching_generation_result WHERE job_id = :jobId
                    """).param("jobId", jobId).query(String.class).single());
            assertEquals("RUN_COACHING_PROMPT_V1", fixture.jdbc.sql("""
                    SELECT provider_prompt_version FROM ai_generation_attempt WHERE job_id = :jobId
                    """).param("jobId", jobId).query(String.class).single());
            assertEquals(0L, fixture.jdbc.sql("""
                    SELECT count(*) FROM run_ai_report WHERE session_id = :session
                    """).param("session", source.currentSessionId()).query(Long.class).single());
        }
    }

    @Test
    void concurrentCreationAtomicallyFreezesAndRetainsOneCoachingJob() throws Exception {
        try (Fixture fixture = fixture(); ExecutorService executor = Executors.newFixedThreadPool(2)) {
            long owner = fixture.user();
            SourceSet source = fixture.currentWithAnchor(owner, 5_000L, 4_800L);
            CoachingGenerationJobCreationService creation = fixture.creation(2);
            TransactionTemplate transaction = new TransactionTemplate(
                    fixture.context.getBean(PlatformTransactionManager.class)
            );
            CountDownLatch ready = new CountDownLatch(2), start = new CountDownLatch(1);
            Future<Optional<Long>> firstCall = executor.submit(() -> {
                ready.countDown(); fixture.await(start);
                return transaction.execute(status -> creation.createPendingFromSourceSet(source.sourceSetId()));
            });
            Future<Optional<Long>> secondCall = executor.submit(() -> {
                ready.countDown(); fixture.await(start);
                return transaction.execute(status -> creation.createPendingFromSourceSet(source.sourceSetId()));
            });
            assertTrue(ready.await(2, TimeUnit.SECONDS));
            start.countDown();
            Optional<Long> firstAttempt = firstCall.get(5, TimeUnit.SECONDS);
            Optional<Long> secondAttempt = secondCall.get(5, TimeUnit.SECONDS);
            assertTrue(firstAttempt.isPresent() || secondAttempt.isPresent());
            Long first = transaction.execute(status -> creation.createPendingFromSourceSet(
                    source.sourceSetId()).orElseThrow());
            Long second = transaction.execute(status -> creation.createPendingFromSourceSet(
                    source.sourceSetId()).orElseThrow());

            assertEquals(first, second);
            assertEquals(1L, fixture.jdbc.sql("""
                    SELECT count(*) FROM ai_generation_input WHERE session_id = :session
                    """).param("session", source.currentSessionId()).query(Long.class).single());
            assertEquals(1L, fixture.jdbc.sql("""
                    SELECT count(*) FROM ai_generation_job
                    WHERE session_id = :session AND job_type = 'RUN_COACHING_V1' AND state = 'PENDING'
                    """).param("session", source.currentSessionId()).query(Long.class).single());
        }
    }

    @Test
    void newlyCreatedInputFreezesEligibleActiveMissionButExistingInputIsNeverBackfilled() {
        try (Fixture fixture = fixture()) {
            long owner = fixture.user();

            SourceSet first = fixture.currentWithAnchor(owner, 4_800L, 4_600L);
            long firstInput = fixture.freezer.freezeIfReady(first.sourceSetId()).orElseThrow();
            long sourceMission = fixture.activeMission(
                    owner, first.currentSessionId(), firstInput, 4_800L
            );

            SourceSet withSource = fixture.sourceSet(
                    owner, Instant.now().plusSeconds(5).truncatedTo(ChronoUnit.MICROS),
                    5_000L, null
            );
            long inputWithSource = fixture.freezer.freezeIfReady(withSource.sourceSetId())
                    .orElseThrow();
            assertEquals(sourceMission, fixture.jdbc.sql("""
                    SELECT source_mission_id
                    FROM run_coaching_input_mission_source
                    WHERE input_id = :inputId
                    """).param("inputId", inputWithSource).query(Long.class).single());
            assertEquals("ACTIVE", fixture.jdbc.sql("""
                    SELECT source_status
                    FROM run_coaching_input_mission_source
                    WHERE input_id = :inputId
                    """).param("inputId", inputWithSource).query(String.class).single());
            assertEquals(4_800L, fixture.jdbc.sql("""
                    SELECT target_metres
                    FROM run_coaching_input_mission_source
                    WHERE input_id = :inputId
                    """).param("inputId", inputWithSource).query(Long.class).single());
            assertThrows(DataAccessException.class, () -> fixture.jdbc.sql("""
                    UPDATE run_coaching_input_mission_source
                    SET target_metres = target_metres + 100
                    WHERE input_id = :inputId
                    """).param("inputId", inputWithSource).update());

            long otherOwner = fixture.user();
            SourceSet sourceLess = fixture.currentWithoutAnchor(otherOwner, 3_000L);
            long oldInput = fixture.freezer.freezeIfReady(sourceLess.sourceSetId()).orElseThrow();
            assertEquals(0L, fixture.missionSourceCount(oldInput));

            SourceSet laterProposal = fixture.currentWithAnchor(otherOwner, 3_100L, 3_000L);
            long laterInput = fixture.freezer.freezeIfReady(laterProposal.sourceSetId()).orElseThrow();
            fixture.activeMission(otherOwner, laterProposal.currentSessionId(), laterInput, 3_100L);
            assertEquals(0L, fixture.missionSourceCount(oldInput));
        }
    }

    @Test
    void proposalDecisionIsOwnerScopedTerminalAndIdempotent() {
        try (Fixture fixture = fixture()) {
            long owner = fixture.user();
            long stranger = fixture.user();
            SourceSet source = fixture.currentWithAnchor(owner, 5_000L, 4_800L);
            long input = fixture.freezer.freezeIfReady(source.sourceSetId()).orElseThrow();
            fixture.proposalResult(owner, source.currentSessionId(), input, 5_100L);
            CoachingProposalDecisionService service = fixture.decisionService();
            var accept = fixture.decision(CoachingProposalDecisionType.ACCEPT, null);

            BaseException hidden = assertThrows(BaseException.class,
                    () -> service.decide(stranger, source.currentSessionId(), accept));
            assertEquals(CommonResponseCode.NOT_FOUND, hidden.getResponseCode());

            var first = service.decide(owner, source.currentSessionId(), accept);
            var duplicate = service.decide(owner, source.currentSessionId(), accept);
            assertFalse(first.noOp());
            assertTrue(duplicate.noOp());
            assertEquals(first.missionId(), duplicate.missionId());
            assertEquals("ACTIVE", first.missionStatus());
            assertEquals(1L, fixture.decisionCount(source.currentSessionId()));
            assertEquals(1L, fixture.activeMissionCount(owner));

            BaseException different = assertThrows(BaseException.class,
                    () -> service.decide(owner, source.currentSessionId(),
                            fixture.decision(CoachingProposalDecisionType.REJECT, null)));
            assertEquals(CoachingDecisionResponseCode.DECISION_CONFLICT,
                    different.getResponseCode());
        }
    }

    @Test
    void expectedActiveReplacementIsAtomicAndStaleRequestsFailClosed() throws Exception {
        try (Fixture fixture = fixture(); ExecutorService executor = Executors.newFixedThreadPool(2)) {
            long owner = fixture.user();
            SourceSet first = fixture.currentWithAnchor(owner, 4_800L, 4_600L);
            long firstInput = fixture.freezer.freezeIfReady(first.sourceSetId()).orElseThrow();
            long firstJob = fixture.proposalResult(
                    owner, first.currentSessionId(), firstInput, 4_800L
            );
            long active = fixture.insertMission(owner, firstJob, null, "ACCEPT", 4_800L);

            SourceSet second = fixture.sourceSet(
                    owner, Instant.now().plusSeconds(5).truncatedTo(ChronoUnit.MICROS),
                    5_000L, null
            );
            long secondInput = fixture.freezer.freezeIfReady(second.sourceSetId()).orElseThrow();
            fixture.proposalResult(owner, second.currentSessionId(), secondInput, 5_100L);

            BaseException stale = assertThrows(BaseException.class,
                    () -> fixture.decisionService().decide(
                            owner, second.currentSessionId(),
                            fixture.decision(CoachingProposalDecisionType.ACCEPT, active + 10_000)
                    ));
            assertEquals(CoachingDecisionResponseCode.ACTIVE_MISSION_CONFLICT,
                    stale.getResponseCode());
            assertEquals("ACTIVE", fixture.missionStatus(active));
            assertEquals(0L, fixture.decisionCount(second.currentSessionId()));

            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            Future<?> one = executor.submit(() -> fixture.concurrentDecision(
                    owner, second.currentSessionId(), active, ready, start
            ));
            Future<?> two = executor.submit(() -> fixture.concurrentDecision(
                    owner, second.currentSessionId(), active, ready, start
            ));
            assertTrue(ready.await(2, TimeUnit.SECONDS));
            start.countDown();
            one.get(5, TimeUnit.SECONDS);
            two.get(5, TimeUnit.SECONDS);

            assertEquals("REPLACED", fixture.missionStatus(active));
            assertEquals(1L, fixture.activeMissionCount(owner));
            assertEquals(1L, fixture.decisionCount(second.currentSessionId()));
            assertEquals(2L, fixture.missionCount(owner));
        }
    }

    @Test
    void concurrentDifferentProposalDecisionsHaveOneTerminalWinner() throws Exception {
        try (Fixture fixture = fixture(); ExecutorService executor = Executors.newFixedThreadPool(2)) {
            long owner = fixture.user();
            SourceSet source = fixture.currentWithAnchor(owner, 5_000L, 4_800L);
            long input = fixture.freezer.freezeIfReady(source.sourceSetId()).orElseThrow();
            fixture.proposalResult(owner, source.currentSessionId(), input, 5_100L);
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);

            Future<String> accept = executor.submit(() -> fixture.racingDecision(
                    owner, source.currentSessionId(), CoachingProposalDecisionType.ACCEPT,
                    ready, start
            ));
            Future<String> reject = executor.submit(() -> fixture.racingDecision(
                    owner, source.currentSessionId(), CoachingProposalDecisionType.REJECT,
                    ready, start
            ));
            assertTrue(ready.await(2, TimeUnit.SECONDS));
            start.countDown();

            assertEquals(
                    java.util.Set.of("OK", CoachingDecisionResponseCode.DECISION_CONFLICT.name()),
                    java.util.Set.of(accept.get(5, TimeUnit.SECONDS),
                            reject.get(5, TimeUnit.SECONDS))
            );
            assertEquals(1L, fixture.decisionCount(source.currentSessionId()));
            assertTrue(fixture.activeMissionCount(owner) <= 1L);
        }
    }

    @Test
    void maintainUsesOnlyFrozenSourceAndCompletedHistoryIsNeverReopened() {
        try (Fixture fixture = fixture()) {
            long owner = fixture.user();
            SourceSet first = fixture.currentWithAnchor(owner, 4_800L, 4_600L);
            long firstInput = fixture.freezer.freezeIfReady(first.sourceSetId()).orElseThrow();
            long firstJob = fixture.proposalResult(
                    owner, first.currentSessionId(), firstInput, 4_800L
            );
            long mission = fixture.insertMission(owner, firstJob, null, "ACCEPT", 4_800L);

            SourceSet completing = fixture.sourceSet(
                    owner, Instant.now().plusSeconds(5).truncatedTo(ChronoUnit.MICROS),
                    5_000L, null
            );
            fixture.completeMission(mission, completing.currentSessionId());
            long input = fixture.freezer.freezeIfReady(completing.sourceSetId()).orElseThrow();
            fixture.proposalResult(owner, completing.currentSessionId(), input, 5_100L);

            BaseException rejectNotAllowed = assertThrows(BaseException.class,
                    () -> fixture.decisionService().decide(
                            owner, completing.currentSessionId(),
                            fixture.decision(CoachingProposalDecisionType.REJECT, null)
                    ));
            assertEquals(CoachingDecisionResponseCode.DECISION_NOT_ALLOWED,
                    rejectNotAllowed.getResponseCode());

            var maintained = fixture.decisionService().decide(
                    owner, completing.currentSessionId(),
                    fixture.decision(CoachingProposalDecisionType.MAINTAIN, null)
            );
            assertEquals("COMPLETED", fixture.missionStatus(mission));
            assertEquals("ACTIVE", maintained.missionStatus());
            assertEquals(4_800L, fixture.missionTarget(maintained.missionId()));
            assertEquals(mission, fixture.missionSource(maintained.missionId()));

            long noSourceOwner = fixture.user();
            SourceSet noSource = fixture.currentWithoutAnchor(noSourceOwner, 3_000L);
            long noSourceInput = fixture.freezer.freezeIfReady(noSource.sourceSetId()).orElseThrow();
            fixture.proposalResult(
                    noSourceOwner, noSource.currentSessionId(), noSourceInput, 3_100L
            );
            BaseException unavailable = assertThrows(BaseException.class,
                    () -> fixture.decisionService().decide(
                            noSourceOwner, noSource.currentSessionId(),
                            fixture.decision(CoachingProposalDecisionType.MAINTAIN, null)
                    ));
            assertEquals(CoachingDecisionResponseCode.MAINTAIN_UNAVAILABLE,
                    unavailable.getResponseCode());
        }
    }

    @Test
    void resultReadsArePureOwnerScopedAndSeenReceiptIsOneWayIdempotent()
            throws Exception {
        try (Fixture fixture = fixture(); ExecutorService executor = Executors.newFixedThreadPool(2)) {
            long owner = fixture.user();
            long stranger = fixture.user();
            SourceSet source = fixture.currentWithAnchor(owner, 5_000L, 4_800L);
            long input = fixture.freezer.freezeIfReady(source.sourceSetId()).orElseThrow();
            fixture.proposalResult(owner, source.currentSessionId(), input, 5_100L);
            CoachingResultService results = fixture.resultService();

            var result = results.get(owner, source.currentSessionId());
            assertFalse(result.seen());
            assertEquals(5_100L, result.proposal().targetMetres());
            assertEquals(0L, fixture.seenCount(source.currentSessionId()));
            assertEquals(1, results.unseen(owner).size());
            assertTrue(results.unseen(stranger).isEmpty());
            assertEquals(0L, fixture.seenCount(source.currentSessionId()));
            BaseException hidden = assertThrows(BaseException.class,
                    () -> results.get(stranger, source.currentSessionId()));
            assertEquals(CommonResponseCode.NOT_FOUND, hidden.getResponseCode());

            CoachingResultSeenService seen = fixture.seenService();
            BaseException hiddenMutation = assertThrows(BaseException.class,
                    () -> seen.markSeen(stranger, source.currentSessionId()));
            assertEquals(CommonResponseCode.NOT_FOUND, hiddenMutation.getResponseCode());

            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            Future<?> first = executor.submit(() -> fixture.concurrentSeen(
                    owner, source.currentSessionId(), ready, start
            ));
            Future<?> second = executor.submit(() -> fixture.concurrentSeen(
                    owner, source.currentSessionId(), ready, start
            ));
            assertTrue(ready.await(2, TimeUnit.SECONDS));
            start.countDown();
            first.get(5, TimeUnit.SECONDS);
            second.get(5, TimeUnit.SECONDS);

            assertEquals(1L, fixture.seenCount(source.currentSessionId()));
            assertThrows(DataAccessException.class, () -> fixture.jdbc.sql("""
                    UPDATE run_coaching_result_seen
                    SET seen_at = seen_at + INTERVAL '1 second'
                    WHERE session_id = :sessionId
                    """).param("sessionId", source.currentSessionId()).update());
            assertTrue(results.get(owner, source.currentSessionId()).seen());
            assertTrue(results.unseen(owner).isEmpty());
            assertEquals(
                    seen.markSeen(owner, source.currentSessionId()).seenAt(),
                    seen.markSeen(owner, source.currentSessionId()).seenAt()
            );
        }
    }

    @Test
    void reportOnlyMaintainUsesFrozenSourceAndConcurrentCompletedCycleConverges()
            throws Exception {
        try (Fixture fixture = fixture(); ExecutorService executor = Executors.newFixedThreadPool(2)) {
            long owner = fixture.user();
            SourceSet first = fixture.currentWithAnchor(owner, 4_800L, 4_600L);
            long firstInput = fixture.freezer.freezeIfReady(first.sourceSetId()).orElseThrow();
            long firstJob = fixture.proposalResult(
                    owner, first.currentSessionId(), firstInput, 4_800L
            );
            long mission = fixture.insertMission(owner, firstJob, null, "ACCEPT", 4_800L);

            SourceSet reportRun = fixture.sourceSet(
                    owner, Instant.now().plusSeconds(5).truncatedTo(ChronoUnit.MICROS),
                    5_000L, null
            );
            fixture.completeMission(mission, reportRun.currentSessionId());
            long input = fixture.freezer.freezeIfReady(reportRun.sourceSetId()).orElseThrow();
            fixture.reportOnlyResult(owner, reportRun.currentSessionId(), input);
            var before = fixture.resultService().get(owner, reportRun.currentSessionId());
            assertTrue(before.maintainAllowed());
            assertFalse(before.rejectAllowed());
            assertNull(before.expectedActiveMissionId());

            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            Future<Long> one = executor.submit(() -> fixture.concurrentReportMaintain(
                    owner, reportRun.currentSessionId(), ready, start
            ));
            Future<Long> two = executor.submit(() -> fixture.concurrentReportMaintain(
                    owner, reportRun.currentSessionId(), ready, start
            ));
            assertTrue(ready.await(2, TimeUnit.SECONDS));
            start.countDown();
            assertEquals(one.get(5, TimeUnit.SECONDS), two.get(5, TimeUnit.SECONDS));

            assertEquals("COMPLETED", fixture.missionStatus(mission));
            assertEquals(2L, fixture.missionCount(owner));
            assertEquals(1L, fixture.activeMissionCount(owner));
            assertEquals(1L, fixture.reportMaintainCount(reportRun.currentSessionId()));
            var after = fixture.resultService().get(owner, reportRun.currentSessionId());
            assertFalse(after.maintainAllowed());
            assertNotNull(after.maintainAction());
        }
    }

    @Test
    void reportOnlyMaintainKeepsActiveSourceAndSourceLessResultHasNoAction() {
        try (Fixture fixture = fixture()) {
            long owner = fixture.user();
            SourceSet first = fixture.currentWithAnchor(owner, 4_800L, 4_600L);
            long firstInput = fixture.freezer.freezeIfReady(first.sourceSetId()).orElseThrow();
            long firstJob = fixture.proposalResult(
                    owner, first.currentSessionId(), firstInput, 4_800L
            );
            long mission = fixture.insertMission(owner, firstJob, null, "ACCEPT", 4_800L);
            SourceSet reportRun = fixture.sourceSet(
                    owner, Instant.now().plusSeconds(5).truncatedTo(ChronoUnit.MICROS),
                    5_000L, null
            );
            long input = fixture.freezer.freezeIfReady(reportRun.sourceSetId()).orElseThrow();
            fixture.reportOnlyResult(owner, reportRun.currentSessionId(), input);

            var maintained = fixture.reportOnlyMaintainService().maintain(
                    owner, reportRun.currentSessionId()
            );
            assertEquals(mission, maintained.missionId());
            assertEquals(1L, fixture.missionCount(owner));
            assertTrue(fixture.reportOnlyMaintainService()
                    .maintain(owner, reportRun.currentSessionId()).noOp());

            long otherOwner = fixture.user();
            SourceSet noSource = fixture.currentWithoutAnchor(otherOwner, 3_000L);
            long noSourceInput = fixture.freezer.freezeIfReady(noSource.sourceSetId()).orElseThrow();
            fixture.reportOnlyResult(otherOwner, noSource.currentSessionId(), noSourceInput);
            assertFalse(fixture.resultService().get(
                    otherOwner, noSource.currentSessionId()
            ).maintainAllowed());
            BaseException unavailable = assertThrows(BaseException.class,
                    () -> fixture.reportOnlyMaintainService().maintain(
                            otherOwner, noSource.currentSessionId()
                    ));
            assertEquals(CoachingDecisionResponseCode.MAINTAIN_UNAVAILABLE,
                    unavailable.getResponseCode());
        }
    }

    @Test
    void coachingClaimIgnoresRunnableLegacyJob() {
        try (Fixture fixture = fixture()) {
            long owner = fixture.user();
            SourceSet source = fixture.currentWithAnchor(owner, 5_000L, 4_800L);
            fixture.context.getBean(CoachingGenerationJobCreationService.class)
                    .createPendingFromSourceSet(source.sourceSetId())
                    .orElseThrow();
            Run legacy = fixture.run(
                    owner,
                    Instant.now().minus(20, ChronoUnit.DAYS).truncatedTo(ChronoUnit.MICROS),
                    3_000L,
                    false
            );
            long legacyJob = fixture.legacyPendingJob(owner, legacy.sessionId());

            var claim = new AiGenerationJobClaimRepository(fixture.jdbc)
                    .claimNextCoaching(
                            "coaching-scope-db",
                            Instant.now(),
                            Instant.now().plusSeconds(30)
                    )
                    .orElseThrow();

            assertEquals(source.currentSessionId(), claim.sessionId());
            assertEquals("RUN_COACHING_V1", claim.jobType());
            assertEquals("PENDING", fixture.jobState(legacyJob));

            AiJobRecoveryScheduler recovery = new AiJobRecoveryScheduler(fixture.jdbc);
            Instant recoveryTime = Instant.now().plusSeconds(60);
            assertEquals(1, recovery.recoverExpiredCoachingLeases(recoveryTime));
            assertEquals("PENDING", fixture.jobState(claim.jobId()));
            assertEquals("PENDING", fixture.jobState(legacyJob));

            fixture.retryable(source.currentSessionId(), 1, 2, "-1 second");
            fixture.retryableJob(legacyJob);
            assertEquals(1, recovery.releaseDueCoachingRetries(Instant.now()));
            assertEquals("PENDING", fixture.jobState(claim.jobId()));
            assertEquals("FAILED_RETRYABLE", fixture.jobState(legacyJob));

            fixture.retryable(source.currentSessionId(), 1, 2, "-1 second");
            assertEquals(1, recovery.releaseDueLegacyRetries(Instant.now()));
            assertEquals("FAILED_RETRYABLE", fixture.jobState(claim.jobId()));
            assertEquals("PENDING", fixture.jobState(legacyJob));
        }
    }

    @Test
    void statusIsOwnerScopedAndExposesOnlyPublicRetryTiming() {
        try (Fixture fixture = fixture()) {
            long owner = fixture.user();
            long stranger = fixture.user();
            SourceSet source = fixture.currentWithAnchor(owner, 5_000L, 4_800L);
            CoachingStatusService service = new CoachingStatusService(
                    new CoachingStatusRepository(fixture.jdbc)
            );
            BaseException beforeJob = assertThrows(
                    BaseException.class,
                    () -> service.get(owner, source.currentSessionId())
            );
            assertEquals(CommonResponseCode.NOT_FOUND, beforeJob.getResponseCode());
            long inputId = fixture.freezer.freezeIfReady(source.sourceSetId()).orElseThrow();
            fixture.coachingJob(owner, source.currentSessionId(), inputId, 3);

            CoachingStatusResponse pending = service.get(owner, source.currentSessionId());
            assertEquals("PENDING", pending.status().name());
            assertFalse(pending.retryAllowed());
            assertNull(pending.retryAvailableAt());

            BaseException hidden = assertThrows(
                    BaseException.class,
                    () -> service.get(stranger, source.currentSessionId())
            );
            assertEquals(CommonResponseCode.NOT_FOUND, hidden.getResponseCode());
            BaseException hiddenRetry = assertThrows(
                    BaseException.class,
                    () -> service.retry(stranger, source.currentSessionId())
            );
            assertEquals(CommonResponseCode.NOT_FOUND, hiddenRetry.getResponseCode());

            fixture.retryable(source.currentSessionId(), 1, 3, "1 hour");
            CoachingStatusResponse future = service.get(owner, source.currentSessionId());
            assertEquals("FAILED_RETRYABLE", future.status().name());
            assertFalse(future.retryAllowed());
            assertNotNull(future.retryAvailableAt());

            fixture.retryable(source.currentSessionId(), 1, 3, "-1 second");
            CoachingStatusResponse due = service.get(owner, source.currentSessionId());
            assertTrue(due.retryAllowed());
            assertNotNull(due.retryAvailableAt());

            fixture.retryable(source.currentSessionId(), 3, 3, "-1 second");
            CoachingStatusResponse exhausted = service.get(owner, source.currentSessionId());
            assertFalse(exhausted.retryAllowed());
            assertNull(exhausted.retryAvailableAt());
        }
    }

    @Test
    void concurrentRetryTransitionsExistingFrozenJobOnceWithoutResetOrInsertion()
            throws Exception {
        try (Fixture fixture = fixture(); ExecutorService executor = Executors.newFixedThreadPool(2)) {
            long owner = fixture.user();
            SourceSet source = fixture.currentWithAnchor(owner, 5_000L, 4_800L);
            long inputId = fixture.freezer.freezeIfReady(source.sourceSetId()).orElseThrow();
            long jobId = fixture.coachingJob(owner, source.currentSessionId(), inputId, 3);
            fixture.retryable(source.currentSessionId(), 1, 3, "-1 second");
            fixture.failedAttempt(jobId, inputId, 1);

            CoachingStatusRepository repository = new CoachingStatusRepository(fixture.jdbc);
            PlatformTransactionManager transactionManager =
                    fixture.context.getBean(PlatformTransactionManager.class);
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            Future<Integer> first = executor.submit(() -> fixture.transactionalRetry(
                    transactionManager, repository, owner, source.currentSessionId(), ready, start
            ));
            Future<Integer> second = executor.submit(() -> fixture.transactionalRetry(
                    transactionManager, repository, owner, source.currentSessionId(), ready, start
            ));
            assertTrue(ready.await(2, TimeUnit.SECONDS));
            start.countDown();

            assertEquals(1, first.get(5, TimeUnit.SECONDS) + second.get(5, TimeUnit.SECONDS));
            assertEquals("PENDING", fixture.jobState(jobId));
            assertEquals(inputId, fixture.jobInputId(jobId));
            assertEquals(1, fixture.jobAttemptCount(jobId));
            assertEquals(1L, fixture.inputCount(source.currentSessionId()));
            assertEquals(1L, fixture.attemptCount(jobId));
            assertEquals(0, repository.retryOwnedDue(owner, source.currentSessionId()));
        }
    }

    @Test
    void retryLeavesFutureAndNonRetryableStatesUnchanged() {
        try (Fixture fixture = fixture()) {
            long owner = fixture.user();
            SourceSet source = fixture.currentWithAnchor(owner, 5_000L, 4_800L);
            long inputId = fixture.freezer.freezeIfReady(source.sourceSetId()).orElseThrow();
            long jobId = fixture.coachingJob(owner, source.currentSessionId(), inputId, 3);
            CoachingStatusRepository repository = new CoachingStatusRepository(fixture.jdbc);

            fixture.retryable(source.currentSessionId(), 1, 3, "1 hour");
            assertEquals(0, repository.retryOwnedDue(owner, source.currentSessionId()));
            assertEquals("FAILED_RETRYABLE", fixture.jobState(jobId));

            for (String state : List.of("PENDING", "PROCESSING", "SUCCEEDED", "FAILED_FINAL")) {
                fixture.jobState(jobId, state);
                assertEquals(0, repository.retryOwnedDue(owner, source.currentSessionId()));
                assertEquals(state, fixture.jobState(jobId));
            }
        }
    }

    @Test
    void workerConnectsFrozenInputToOneAuditedStructuredCoachingResult() {
        try (Fixture fixture = fixture(); ExecutorService executor = Executors.newSingleThreadExecutor()) {
            long owner = fixture.user();
            SourceSet source = fixture.currentWithPriorEvaluation(
                    owner, 5_000L, true
            );
            CoachingGenerationJobCreationService creation = fixture.creation(2);
            TransactionTemplate transaction = new TransactionTemplate(fixture.context.getBean(PlatformTransactionManager.class));
            transaction.executeWithoutResult(status -> creation.createPendingFromSourceSet(source.sourceSetId()).orElseThrow());
            String[] outbound = new String[1];
            var transport = (com.runningcity.report.provider.gateway.ProviderTransport) call -> {
                outbound[0] = call.prompt();
                String body = "{\"output_kind\":\"RUN_COACHING_RESULT\",\"schema_version\":1,\"result_kind\":\"PROPOSAL\",\"report\":{\"text\":\"요약\",\"evidence_refs\":[\"CURRENT_DISTANCE_OUTCOME\"]},\"proposal\":{\"metric\":\"DISTANCE\",\"operator\":\"GTE\",\"unit\":\"METRES\",\"target_metres\":5000,\"reason\":\"범위 내 목표\",\"evidence_refs\":[\"CURRENT_DISTANCE_OUTCOME\",\"PRIOR_MISSION_EVALUATION\"]}}";
                return new ProviderTransportResult(body.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                        new ProviderResponseMetadata("fake", null, 1L, 2L, 3L, 4L));
            };
            AiModelPort coaching = new RunCoachingGatewayModelPort(new CanonicalRunCoachingInputResolver(),
                    new CoachingProviderRequestProjector(), new ProviderCoachingGateway(transport));
            AiModelPort legacy = (request, timeout) -> { throw new AssertionError("legacy route used"); };
            AiRecoveryProperties properties = new AiRecoveryProperties();
            properties.setMaxAttempts(2); properties.setProviderTimeout(Duration.ofSeconds(2));
            properties.setLeaseDuration(Duration.ofSeconds(20)); properties.setBackoff(List.of(Duration.ofSeconds(1)));
            AiJobWorker worker = new AiJobWorker("connected-db", new AiGenerationJobClaimRepository(fixture.jdbc),
                    new AiJobAttemptService(fixture.jdbc), new AiJobRetryPolicy(properties),
                    new AiModelTypeRouter(legacy, coaching), properties, Clock.systemUTC(), executor);

            assertEquals(AiJobWorker.RunOutcome.SUCCEEDED, worker.runOne());
            assertEquals(1L, fixture.jdbc.sql("SELECT count(*) FROM run_coaching_generation_result WHERE input_id = (SELECT input_id FROM ai_generation_job WHERE session_id=:session)")
                    .param("session", source.currentSessionId()).query(Long.class).single());
            String storedHash = fixture.jdbc.sql("SELECT provider_request_sha256 FROM ai_generation_attempt WHERE job_id=(SELECT job_id FROM ai_generation_job WHERE session_id=:session)")
                    .param("session", source.currentSessionId()).query(String.class).single();
            assertEquals(sha256(outbound[0]), storedHash);
            assertEquals("RUN_COACHING_PROMPT_V5", fixture.scalarString("""
                    SELECT provider_prompt_version FROM ai_generation_attempt
                    WHERE job_id=(SELECT job_id FROM ai_generation_job
                                  WHERE session_id=:session)
                    """, source.currentSessionId()));
            assertTrue(outbound[0].contains(
                    "select only values actually present in available_evidence_refs"
            ));
            assertTrue(outbound[0].contains("include at least 1 value"));
            assertFalse(outbound[0].contains("at most 3"));
            assertTrue(outbound[0].contains(
                    "do not include a value merely because it is available"
            ));
            assertTrue(outbound[0].contains(
                    "Validate report.evidence_refs and proposal.evidence_refs independently"
            ));
            assertEquals(1, fixture.jdbc.sql("""
                    SELECT provider_call_count FROM ai_generation_attempt
                    WHERE job_id=(SELECT job_id FROM ai_generation_job
                                  WHERE session_id=:session)
                    """).param("session", source.currentSessionId())
                    .query(Integer.class).single());
            assertEquals(1L, fixture.jdbc.sql("""
                    SELECT count(*) FROM ai_generation_attempt
                    WHERE job_id=(SELECT job_id FROM ai_generation_job
                                  WHERE session_id=:session)
                      AND provider_call_started_at IS NOT NULL
                    """).param("session", source.currentSessionId())
                    .query(Long.class).single());
            assertNull(fixture.jdbc.sql("""
                    SELECT provider_validation_detail_code
                    FROM ai_generation_attempt
                    WHERE job_id=(SELECT job_id FROM ai_generation_job
                                  WHERE session_id=:session)
                    """).param("session", source.currentSessionId())
                    .query(String.class).optional().orElse(null));
            assertEquals(0L, fixture.jdbc.sql("SELECT count(*) FROM run_ai_report WHERE session_id=:session")
                    .param("session", source.currentSessionId()).query(Long.class).single());
        }
    }

    @Test
    void coachingProviderFailuresRetainAuditWithoutPersistingResults() {
        try (Fixture fixture = fixture(); ExecutorService executor = Executors.newSingleThreadExecutor()) {
            long owner = fixture.user();
            SourceSet source = fixture.currentWithAnchor(owner, 5_000L, 4_800L);
            CoachingGenerationJobCreationService creation = fixture.creation(2);
            TransactionTemplate transaction = new TransactionTemplate(fixture.context.getBean(PlatformTransactionManager.class));
            transaction.executeWithoutResult(status -> creation.createPendingFromSourceSet(source.sourceSetId()).orElseThrow());
            var transport = (com.runningcity.report.provider.gateway.ProviderTransport) call -> {
                throw new ProviderCallException(new ProviderFailure(ProviderFailureCode.HTTP_429, true,
                        RetryAfterObservation.unavailable()));
            };
            AiModelPort coaching = new RunCoachingGatewayModelPort(new CanonicalRunCoachingInputResolver(),
                    new CoachingProviderRequestProjector(), new ProviderCoachingGateway(transport));
            AiRecoveryProperties properties = new AiRecoveryProperties();
            properties.setMaxAttempts(2); properties.setProviderTimeout(Duration.ofSeconds(2));
            properties.setLeaseDuration(Duration.ofSeconds(20)); properties.setBackoff(List.of(Duration.ofSeconds(1)));
            AiJobWorker worker = new AiJobWorker("failure-db", new AiGenerationJobClaimRepository(fixture.jdbc),
                    new AiJobAttemptService(fixture.jdbc), new AiJobRetryPolicy(properties),
                    new AiModelTypeRouter((request, timeout) -> new AiModelResult("legacy", "unused"), coaching),
                    properties, Clock.systemUTC(), executor);

            assertEquals(AiJobWorker.RunOutcome.FAILED_RETRYABLE, worker.runOne());
            assertEquals("FAILED_RETRYABLE", fixture.jdbc.sql("SELECT state FROM ai_generation_job WHERE session_id=:session")
                    .param("session", source.currentSessionId()).query(String.class).single());
            assertEquals(1L, fixture.jdbc.sql("SELECT count(*) FROM ai_generation_attempt WHERE job_id=(SELECT job_id FROM ai_generation_job WHERE session_id=:session) AND provider_request_sha256 IS NOT NULL")
                    .param("session", source.currentSessionId()).query(Long.class).single());
            assertEquals(0L, fixture.jdbc.sql("SELECT count(*) FROM run_coaching_generation_result WHERE input_id=(SELECT input_id FROM ai_generation_job WHERE session_id=:session)")
                    .param("session", source.currentSessionId()).query(Long.class).single());
            assertEquals(0L, fixture.jdbc.sql("SELECT count(*) FROM run_ai_report WHERE session_id=:session")
                    .param("session", source.currentSessionId()).query(Long.class).single());
        }
    }

    @Test
    void domainValidationFailurePersistsOnlyAllowlistedAttemptDetail() {
        try (Fixture fixture = fixture();
             ExecutorService executor = Executors.newSingleThreadExecutor()) {
            long owner = fixture.user();
            SourceSet source = fixture.currentWithPriorEvaluation(
                    owner, 5_000L, false
            );
            CoachingGenerationJobCreationService creation = fixture.creation(2);
            new TransactionTemplate(
                    fixture.context.getBean(PlatformTransactionManager.class)
            ).executeWithoutResult(status -> creation.createPendingFromSourceSet(
                    source.sourceSetId()
            ).orElseThrow());
            var transport = (com.runningcity.report.provider.gateway.ProviderTransport) call -> {
                String body = "{\"output_kind\":\"RUN_COACHING_RESULT\"," +
                        "\"schema_version\":1,\"result_kind\":\"PROPOSAL\"," +
                        "\"report\":{\"text\":\"synthetic\",\"evidence_refs\":" +
                        "[\"PRIOR_DISTANCE_ANCHOR\"]},\"proposal\":{" +
                        "\"metric\":\"DISTANCE\",\"operator\":\"GTE\"," +
                        "\"unit\":\"METRES\",\"target_metres\":5000," +
                        "\"reason\":\"synthetic\",\"evidence_refs\":" +
                        "[\"CURRENT_DISTANCE_OUTCOME\"]}}";
                return new ProviderTransportResult(
                        body.getBytes(StandardCharsets.UTF_8),
                        new ProviderResponseMetadata("fake", null, 1L, 2L, 3L, 4L)
                );
            };
            AiModelPort coaching = new RunCoachingGatewayModelPort(
                    new CanonicalRunCoachingInputResolver(),
                    new CoachingProviderRequestProjector(),
                    new ProviderCoachingGateway(transport)
            );
            AiRecoveryProperties properties = new AiRecoveryProperties();
            properties.setMaxAttempts(2);
            properties.setProviderTimeout(Duration.ofSeconds(2));
            properties.setLeaseDuration(Duration.ofSeconds(20));
            properties.setBackoff(List.of(Duration.ofSeconds(1)));
            AiJobWorker worker = new AiJobWorker(
                    "validation-detail-db",
                    new AiGenerationJobClaimRepository(fixture.jdbc),
                    new AiJobAttemptService(fixture.jdbc),
                    new AiJobRetryPolicy(properties),
                    new AiModelTypeRouter(
                            (request, timeout) -> new AiModelResult("legacy", "unused"),
                            coaching
                    ),
                    properties, Clock.systemUTC(), executor
            );

            ch.qos.logback.classic.Logger workerLogger =
                    (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(
                            AiJobWorker.class
                    );
            ch.qos.logback.core.read.ListAppender<
                    ch.qos.logback.classic.spi.ILoggingEvent> appender =
                    new ch.qos.logback.core.read.ListAppender<>();
            appender.start();
            workerLogger.addAppender(appender);
            AiJobWorker.RunOutcome outcome;
            try {
                outcome = worker.runOne();
            } finally {
                workerLogger.detachAppender(appender);
                appender.stop();
            }

            assertEquals(AiJobWorker.RunOutcome.FAILED_FINAL, outcome);
            assertEquals("VALIDATION_DOMAIN", fixture.scalarString("""
                    SELECT last_error_code FROM ai_generation_job
                    WHERE session_id=:session
                    """, source.currentSessionId()));
            assertEquals("OUTPUT_EVIDENCE", fixture.scalarString("""
                    SELECT attempt.provider_validation_detail_code
                    FROM ai_generation_attempt attempt
                    JOIN ai_generation_job job ON job.job_id=attempt.job_id
                    WHERE job.session_id=:session
                    """, source.currentSessionId()));
            assertEquals("RUN_COACHING_PROMPT_V5", fixture.scalarString("""
                    SELECT attempt.provider_prompt_version
                    FROM ai_generation_attempt attempt
                    JOIN ai_generation_job job ON job.job_id=attempt.job_id
                    WHERE job.session_id=:session
                    """, source.currentSessionId()));
            assertTrue(appender.list.stream().anyMatch(event ->
                    event.getLevel() == ch.qos.logback.classic.Level.WARN
                            && event.getFormattedMessage().contains(
                            "validationDetailCode=OUTPUT_EVIDENCE"
                    )
            ));
            assertEquals(0L, fixture.jdbc.sql("""
                    SELECT count(*) FROM run_coaching_generation_result result
                    JOIN ai_generation_job job ON job.input_id=result.input_id
                    WHERE job.session_id=:session
                    """).param("session", source.currentSessionId())
                    .query(Long.class).single());

            assertThrows(DataAccessException.class, () -> fixture.jdbc.sql("""
                    UPDATE ai_generation_attempt attempt
                    SET provider_validation_detail_code='RAW_PROVIDER_BODY'
                    FROM ai_generation_job job
                    WHERE attempt.job_id=job.job_id AND job.session_id=:session
                    """).param("session", source.currentSessionId()).update());
            assertThrows(DataAccessException.class, () -> fixture.jdbc.sql("""
                    UPDATE ai_generation_attempt attempt
                    SET error_code='VALIDATION_SCHEMA',
                        provider_validation_detail_code='TARGET_RANGE'
                    FROM ai_generation_job job
                    WHERE attempt.job_id=job.job_id AND job.session_id=:session
                    """).param("session", source.currentSessionId()).update());
        }
    }

    @Test
    void rejectedProviderHandoffPersistsRetryableInfrastructureOutcomeWithoutCallingProvider() {
        try (Fixture fixture = fixture(); ExecutorService executor = new RejectingExecutor()) {
            long owner = fixture.user();
            SourceSet source = fixture.currentWithAnchor(owner, 5_000L, 4_800L);
            CoachingGenerationJobCreationService creation = fixture.creation(3);
            new TransactionTemplate(fixture.context.getBean(PlatformTransactionManager.class))
                    .executeWithoutResult(status -> creation.createPendingFromSourceSet(
                            source.sourceSetId()
                    ).orElseThrow());
            java.util.concurrent.atomic.AtomicInteger providerCalls =
                    new java.util.concurrent.atomic.AtomicInteger();
            AiModelPort provider = new AiModelPort() {
                @Override
                public AiModelResult generate(
                        com.runningcity.report.job.port.AiModelRequest request,
                        Duration timeout
                ) {
                    providerCalls.incrementAndGet();
                    throw new AssertionError("rejected task reached provider");
                }

                @Override
                public Optional<AiProviderRequestAudit> requestAudit(
                        com.runningcity.report.job.port.AiModelRequest request
                ) {
                    return Optional.of(new AiProviderRequestAudit(
                            "2", "RUN_COACHING_PROMPT_V2", request.canonicalSha256()
                    ));
                }
            };
            AiJobWorker worker = new AiJobWorker(
                    "rejected-handoff-db",
                    new AiGenerationJobClaimRepository(fixture.jdbc),
                    new AiJobAttemptService(fixture.jdbc),
                    new AiJobRetryPolicy(List.of(
                            Duration.ofSeconds(30), Duration.ofMinutes(2)
                    )),
                    provider, Duration.ofSeconds(1), Duration.ofSeconds(2),
                    AiJobWorker.ClaimScope.COACHING, Clock.systemUTC(), executor
            );

            assertEquals(AiJobWorker.RunOutcome.FAILED_RETRYABLE, worker.runOne());
            assertEquals(0, providerCalls.get());
            assertEquals("FAILED_RETRYABLE", fixture.scalarString("""
                    SELECT state FROM ai_generation_job WHERE session_id=:session
                    """, source.currentSessionId()));
            assertEquals("FAILED_RETRYABLE", fixture.scalarString("""
                    SELECT attempt.outcome FROM ai_generation_attempt attempt
                    JOIN ai_generation_job job ON job.job_id=attempt.job_id
                    WHERE job.session_id=:session
                    """, source.currentSessionId()));
            assertEquals("INFRASTRUCTURE_TEMPORARY", fixture.scalarString("""
                    SELECT attempt.error_code FROM ai_generation_attempt attempt
                    JOIN ai_generation_job job ON job.job_id=attempt.job_id
                    WHERE job.session_id=:session
                    """, source.currentSessionId()));
            assertEquals(0, fixture.jdbc.sql("""
                    SELECT attempt.provider_call_count FROM ai_generation_attempt attempt
                    JOIN ai_generation_job job ON job.job_id=attempt.job_id
                    WHERE job.session_id=:session
                    """).param("session", source.currentSessionId())
                    .query(Integer.class).single());
            assertEquals(0L, fixture.jdbc.sql("""
                    SELECT count(*) FROM ai_generation_attempt attempt
                    JOIN ai_generation_job job ON job.job_id=attempt.job_id
                    WHERE job.session_id=:session
                      AND attempt.provider_call_started_at IS NOT NULL
                    """).param("session", source.currentSessionId())
                    .query(Long.class).single());
            assertEquals(1L, fixture.jdbc.sql("""
                    SELECT count(*) FROM ai_generation_job
                    WHERE session_id=:session AND next_attempt_at IS NOT NULL
                    """).param("session", source.currentSessionId())
                    .query(Long.class).single());
        }
    }

    @Test
    void expiredTestLeaseCapturesAuditAndPreProviderCompletionFailureBeforeRecovery() {
        try (Fixture fixture = fixture(); ExecutorService executor = Executors.newSingleThreadExecutor()) {
            long owner = fixture.user();
            SourceSet source = fixture.currentWithAnchor(owner, 5_000L, 4_800L);
            new TransactionTemplate(
                    fixture.context.getBean(PlatformTransactionManager.class)
            ).executeWithoutResult(status -> fixture.creation(3)
                    .createPendingFromSourceSet(source.sourceSetId()).orElseThrow());
            AtomicInteger providerCalls = new AtomicInteger();
            AiModelPort provider = new AiModelPort() {
                @Override
                public AiModelResult generate(
                        com.runningcity.report.job.port.AiModelRequest request,
                        Duration timeout
                ) {
                    providerCalls.incrementAndGet();
                    throw new AssertionError("expired lease reached provider");
                }

                @Override
                public Optional<AiProviderRequestAudit> requestAudit(
                        com.runningcity.report.job.port.AiModelRequest request
                ) {
                    return Optional.of(new AiProviderRequestAudit(
                            "2", "RUN_COACHING_PROMPT_V2", request.canonicalSha256()
                    ));
                }
            };
            Instant claimedAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
            Clock clock = new FirstThenFixedClock(
                    claimedAt, claimedAt.plusSeconds(3)
            );
            AiJobWorker worker = new AiJobWorker(
                    "expired-admission-db",
                    new AiGenerationJobClaimRepository(fixture.jdbc),
                    new AiJobAttemptService(fixture.jdbc),
                    new AiJobRetryPolicy(List.of(
                            Duration.ofSeconds(30), Duration.ofMinutes(2)
                    )),
                    provider, Duration.ofSeconds(1), Duration.ofMillis(100),
                    Duration.ofSeconds(2), AiJobWorker.ClaimScope.COACHING,
                    clock, executor
            );

            ConcurrencyFailureException failure = assertThrows(
                    ConcurrencyFailureException.class, worker::runOne
            );
            assertEquals("pre-provider completion lost lease or input identity",
                    failure.getMessage());
            assertEquals(0, providerCalls.get());
            assertEquals("PROCESSING", fixture.scalarString("""
                    SELECT state FROM ai_generation_job WHERE session_id=:session
                    """, source.currentSessionId()));
            assertEquals(0, fixture.jdbc.sql("""
                    SELECT provider_call_count FROM ai_generation_attempt attempt
                    JOIN ai_generation_job job ON job.job_id=attempt.job_id
                    WHERE job.session_id=:session
                    """).param("session", source.currentSessionId())
                    .query(Integer.class).single());
            assertEquals(0L, fixture.jdbc.sql("""
                    SELECT count(*) FROM ai_generation_attempt attempt
                    JOIN ai_generation_job job ON job.job_id=attempt.job_id
                    WHERE job.session_id=:session AND attempt.outcome IS NOT NULL
                    """).param("session", source.currentSessionId())
                    .query(Long.class).single());

            assertEquals(1, new AiJobRecoveryScheduler(fixture.jdbc)
                    .recoverExpiredCoachingLeases(claimedAt.plusSeconds(3)));
            assertEquals("PENDING", fixture.scalarString("""
                    SELECT state FROM ai_generation_job WHERE session_id=:session
                    """, source.currentSessionId()));
            assertEquals("LEASE_EXPIRED", fixture.scalarString("""
                    SELECT attempt.outcome FROM ai_generation_attempt attempt
                    JOIN ai_generation_job job ON job.job_id=attempt.job_id
                    WHERE job.session_id=:session
                    """, source.currentSessionId()));
        }
    }

    @Test
    void coachingValidationFailureIsFinalWithoutAnyPersistedResult() {
        try (Fixture fixture = fixture(); ExecutorService executor = Executors.newSingleThreadExecutor()) {
            long owner = fixture.user(); SourceSet source = fixture.currentWithAnchor(owner, 5_000L, 4_800L);
            CoachingGenerationJobCreationService creation = fixture.creation(1);
            new TransactionTemplate(fixture.context.getBean(PlatformTransactionManager.class)).executeWithoutResult(
                    status -> creation.createPendingFromSourceSet(source.sourceSetId()).orElseThrow());
            var transport = (com.runningcity.report.provider.gateway.ProviderTransport) call ->
                    new ProviderTransportResult("{}".getBytes(StandardCharsets.UTF_8),
                            new ProviderResponseMetadata("fake", null, null, null, null, 1L));
            AiModelPort coaching = new RunCoachingGatewayModelPort(new CanonicalRunCoachingInputResolver(),
                    new CoachingProviderRequestProjector(), new ProviderCoachingGateway(transport));
            AiRecoveryProperties properties = new AiRecoveryProperties(); properties.setMaxAttempts(1);
            properties.setProviderTimeout(Duration.ofSeconds(2)); properties.setLeaseDuration(Duration.ofSeconds(20));
            AiJobWorker worker = new AiJobWorker("validation-db", new AiGenerationJobClaimRepository(fixture.jdbc),
                    new AiJobAttemptService(fixture.jdbc), new AiJobRetryPolicy(properties),
                    new AiModelTypeRouter((request, timeout) -> new AiModelResult("legacy", "unused"), coaching),
                    properties, Clock.systemUTC(), executor);
            assertEquals(AiJobWorker.RunOutcome.FAILED_FINAL, worker.runOne());
            assertEquals("FAILED_FINAL", fixture.jdbc.sql("SELECT state FROM ai_generation_job WHERE session_id=:session")
                    .param("session", source.currentSessionId()).query(String.class).single());
            assertEquals(0L, fixture.jdbc.sql("SELECT count(*) FROM run_coaching_generation_result WHERE input_id=(SELECT input_id FROM ai_generation_job WHERE session_id=:session)")
                    .param("session", source.currentSessionId()).query(Long.class).single());
            assertEquals(0L, fixture.jdbc.sql("SELECT count(*) FROM run_ai_report WHERE session_id=:session")
                    .param("session", source.currentSessionId()).query(Long.class).single());
        }
    }

    @Test
    void staleCoachingCompletionCannotPersistResultAndRecoveryRequeuesJob() {
        try (Fixture fixture = fixture()) {
            long owner = fixture.user(); SourceSet source = fixture.currentWithAnchor(owner, 5_000L, 4_800L);
            long inputId = fixture.freezer.freezeIfReady(source.sourceSetId()).orElseThrow();
            long jobId = fixture.jdbc.sql("INSERT INTO ai_generation_job (user_id,session_id,input_id,job_type,state,max_attempts) VALUES (:owner,:session,:input,'RUN_COACHING_V1','PENDING',2) RETURNING job_id")
                    .param("owner", owner).param("session", source.currentSessionId()).param("input", inputId).query(Long.class).single();
            Instant now = Instant.parse("2026-09-05T00:00:00Z");
            var claims = new AiGenerationJobClaimRepository(fixture.jdbc);
            var claim = claims.claimNext("stale-db", now, now.plusSeconds(1)).orElseThrow();
            AiJobAttemptService attempts = new AiJobAttemptService(fixture.jdbc);
            attempts.markProviderCallStarted(claim, "stale-db", now,
                    new AiProviderRequestAudit("1", "RUN_COACHING_PROMPT_V1", "c".repeat(64)));
            RunCoachingOutputV1 output = new RunCoachingOutputV1(RunCoachingOutputV1.OUTPUT_KIND, 1,
                    RunCoachingOutputV1.ResultKind.REPORT_ONLY,
                    new RunCoachingOutputV1.Report("요약", List.of(RunCoachingOutputV1.EvidenceRef.CURRENT_DISTANCE_OUTCOME)), null);
            AiModelResult result = AiModelResult.coaching("fake", new ProviderCoachingResult(
                    new ValidatedCoachingOutputV1(output, DistanceEnvelopeResult.NoProposalReason.DISTANCE_MISSING),
                    new ProviderResponseMetadata("fake", null, null, null, null, 1L)));
            assertThrows(org.springframework.dao.ConcurrencyFailureException.class,
                    () -> attempts.completeCoachingSuccess(claim, "stale-db", result, now.plusSeconds(2)));
            assertEquals(0L, fixture.jdbc.sql("SELECT count(*) FROM run_coaching_generation_result WHERE job_id=:job")
                    .param("job", jobId).query(Long.class).single());
            assertEquals(1, new AiJobRecoveryScheduler(fixture.jdbc).recoverExpiredLeases(now.plusSeconds(2)));
            assertEquals("PENDING", fixture.jdbc.sql("SELECT state FROM ai_generation_job WHERE job_id=:job")
                    .param("job", jobId).query(String.class).single());
        }
    }

    private Fixture fixture() {
        String url = System.getenv("AI_RECOVERY_DB_URL");
        Assumptions.assumeTrue(url != null, "run through tools/ai_recovery_db_contract.py");
        return new Fixture(new DriverManagerDataSource(
                url,
                System.getenv("AI_RECOVERY_DB_USER"),
                System.getenv("AI_RECOVERY_DB_PASSWORD")
        ));
    }

    private static String sha256(String text) {
        try {
            return java.util.HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    @Configuration
    @EnableTransactionManagement(proxyTargetClass = true)
    static class TransactionConfiguration {
    }

    private static final class Fixture implements AutoCloseable {
        private final AnnotationConfigApplicationContext context;
        private final JdbcClient jdbc;
        private final List<Long> users = new ArrayList<>();
        private final CoachingReadinessActivator activator;
        private final CoachingInputFreezer freezer;
        private final CoachingInputReconciler reconciler;
        private final CoachingJobDispatcher dispatcher;

        private Fixture(DriverManagerDataSource dataSource) {
            dispatcher = mock(CoachingJobDispatcher.class);
            context = new AnnotationConfigApplicationContext();
            context.register(TransactionConfiguration.class);
            context.registerBean(DataSource.class, () -> dataSource);
            context.registerBean(PlatformTransactionManager.class,
                    () -> new DataSourceTransactionManager(dataSource));
            context.registerBean(JdbcClient.class, () -> JdbcClient.create(dataSource));
            context.registerBean(CoachingReadinessRepository.class);
            context.registerBean(CoachingReadinessActivator.class);
            context.registerBean(CoachingInputRepository.class);
            context.registerBean(CoachingInputFreezer.class);
            context.registerBean(CoachingSessionLaneRepository.class);
            context.registerBean(CoachingSessionLaneService.class);
            context.registerBean(CoachingWorkerProperties.class);
            context.registerBean(CoachingJobDispatcher.class, () -> dispatcher);
            context.registerBean(CoachingJobReadyWakeListener.class);
            context.registerBean(CoachingGenerationJobCreationService.class);
            context.registerBean(CoachingInputReconciler.class);
            context.registerBean(MissionEvaluationRepository.class);
            context.registerBean(MissionEvaluationService.class);
            context.registerBean(CoachingProposalDecisionRepository.class);
            context.registerBean(CoachingProposalDecisionService.class);
            context.registerBean(ReportOnlyMaintainRepository.class);
            context.registerBean(ReportOnlyMaintainService.class);
            context.registerBean(ObjectMapper.class);
            context.registerBean(CoachingResultRepository.class);
            context.registerBean(CoachingResultService.class);
            context.registerBean(CoachingResultSeenRepository.class);
            context.registerBean(CoachingResultSeenService.class);
            context.refresh();
            jdbc = context.getBean(JdbcClient.class);
            activator = context.getBean(CoachingReadinessActivator.class);
            freezer = context.getBean(CoachingInputFreezer.class);
            reconciler = context.getBean(CoachingInputReconciler.class);
        }

        private long user() {
            long id = jdbc.sql("INSERT INTO users (email) VALUES (:email) RETURNING user_id")
                    .param("email", "coaching-input-" + UUID.randomUUID() + "@example.invalid")
                    .query(Long.class).single();
            users.add(id);
            return id;
        }

        private SourceSet currentWithAnchor(long owner, long currentMetres, long anchorMetres) {
            Instant currentStart = Instant.now().truncatedTo(ChronoUnit.MICROS);
            Run anchor = run(owner, currentStart.minus(7, ChronoUnit.DAYS), anchorMetres, false);
            return sourceSet(owner, currentStart, currentMetres, anchor.snapshotId());
        }

        private SourceSet currentWithoutAnchor(long owner, long currentMetres) {
            return sourceSet(owner, Instant.now().truncatedTo(ChronoUnit.MICROS), currentMetres, null);
        }

        private SourceSet currentWithPriorEvaluation(
                long owner,
                long currentMetres,
                boolean anchorAvailable
        ) {
            Instant seedStart = Instant.now().truncatedTo(ChronoUnit.MICROS);
            SourceSet seed = sourceSet(owner, seedStart, 4_800L, null);
            long seedInput = freezer.freezeIfReady(seed.sourceSetId()).orElseThrow();
            long mission = activeMission(owner, seed.currentSessionId(), seedInput, 5_000L);
            Run current = boundRun(
                    owner, currentMetres, mission,
                    seedStart.plus(anchorAvailable ? 1 : 60, ChronoUnit.DAYS)
            );
            context.getBean(MissionEvaluationService.class)
                    .evaluate(current.sessionId()).orElseThrow();
            CoachingReadinessSourceSet sourceSet = activator.activateIfReady(
                    current.sessionId()
            ).orElseThrow();
            return new SourceSet(
                    sourceSet.sourceSetId(), current.sessionId(), current.snapshotId(),
                    anchorAvailable ? seed.currentSnapshotId() : null
            );
        }

        private SourceSet legacyCurrent(long owner, long currentMetres) {
            Instant start = Instant.now().truncatedTo(ChronoUnit.MICROS);
            Run current = run(owner, start, currentMetres, true, false);
            CoachingReadinessSourceSet sourceSet = activator.activateIfReady(current.sessionId())
                    .orElseThrow();
            return new SourceSet(
                    sourceSet.sourceSetId(), current.sessionId(), current.snapshotId(), null
            );
        }

        private SourceSet sourceSet(
                long owner,
                Instant currentStart,
                long currentMetres,
                Long ignoredAnchorSnapshot
        ) {
            Run current = run(owner, currentStart, currentMetres, true);
            CoachingReadinessSourceSet sourceSet = activator.activateIfReady(current.sessionId())
                    .orElseThrow();
            return new SourceSet(sourceSet.sourceSetId(), current.sessionId(), current.snapshotId(),
                    ignoredAnchorSnapshot == null ? null : ignoredAnchorSnapshot);
        }

        private Run run(long owner, Instant start, long metres, boolean submitted) {
            return run(owner, start, metres, submitted, submitted);
        }

        private Run run(
                long owner,
                Instant start,
                long metres,
                boolean submitted,
                boolean selected
        ) {
            Instant terminalAt = start.plusSeconds(1_801);
            long session = jdbc.sql("""
                    INSERT INTO run_session (
                        user_id, type, device_type, start_time, end_time,
                        finish_payload_schema_version, finish_payload_sha256,
                        reflection_wait_started_at, reflection_deadline_at,
                        reflection_terminal_reason, reflection_terminal_at,
                        coaching_generation_lane,
                        coaching_selection_policy_version,
                        coaching_selected_at
                    ) VALUES (
                        :owner, 'NORMAL', 'PHONE', :start, :end, 1, :sha,
                        :wait, :deadline, :reason, :terminalAt,
                        :lane, :policy, :selectedAt
                    ) RETURNING session_id
                    """)
                    .param("owner", owner).param("start", offset(start))
                    .param("end", offset(start.plusSeconds(1_800)))
                    .param("sha", sha(owner, start)).param("wait", offset(start.plusSeconds(1_800)))
                    .param("deadline", offset(start.plusSeconds(3_600)))
                    .param("reason", submitted ? "SUBMITTED" : "SKIPPED_BY_USER")
                    .param("terminalAt", offset(terminalAt))
                    .param("lane", selected ? "COACHING_V1" : null)
                    .param("policy", selected ? "RCV2-COACHING-ADMISSION-001" : null)
                    .param("selectedAt", selected ? offset(start) : null)
                    .query(Long.class).single();
            if (submitted) {
                jdbc.sql("""
                        INSERT INTO run_reflection_version (
                            session_id, version_no, command_id, perceived_effort,
                            satisfaction, note, updated_at
                        ) VALUES (:session, 1, :command, 1, 3, NULL, :updatedAt)
                        """).param("session", session).param("command", UUID.randomUUID())
                        .param("updatedAt", offset(terminalAt)).update();
            }
            long snapshot = jdbc.sql("""
                    INSERT INTO run_distance_analysis_snapshot (
                        source_session_id, owner_user_id, source_run_type,
                        source_device_type, source_finish_schema_version,
                        source_finish_sha256, snapshot_contract_version, source, unit,
                        status, reason, canonical_metres
                    ) SELECT session_id, user_id, type, device_type,
                             finish_payload_schema_version, finish_payload_sha256,
                             'RCV2-DISTANCE-SNAPSHOT-001', 'ROUTE_DERIVED', 'METRES',
                             'AVAILABLE', 'NONE', :metres
                    FROM run_session WHERE session_id = :session AND user_id = :owner
                    RETURNING analysis_snapshot_id
                    """).param("metres", metres).param("session", session).param("owner", owner)
                    .query(Long.class).single();
            return new Run(session, snapshot);
        }

        private Run boundRun(long owner, long metres, long missionId) {
            return boundRun(
                    owner, metres, missionId,
                    Instant.now().truncatedTo(ChronoUnit.MICROS)
            );
        }

        private Run boundRun(
                long owner,
                long metres,
                long missionId,
                Instant start
        ) {
            Instant terminalAt = start.plusSeconds(1_801);
            long session = jdbc.sql("""
                    INSERT INTO run_session (
                        user_id, type, device_type, start_time, end_time,
                        finish_payload_schema_version, finish_payload_sha256,
                        reflection_wait_started_at, reflection_deadline_at,
                        reflection_terminal_reason, reflection_terminal_at,
                        coaching_generation_lane,
                        coaching_selection_policy_version, coaching_selected_at,
                        coaching_binding_contract_version,
                        coaching_mission_at_start_id
                    ) VALUES (
                        :owner, 'NORMAL', 'PHONE', :start, :end, 1, :sha,
                        :wait, :deadline, 'SKIPPED_BY_USER', :terminalAt,
                        'COACHING_V1', 'RCV2-COACHING-ADMISSION-001', :start,
                        'RCV2-COACHING-SESSION-BINDING-001', :mission
                    ) RETURNING session_id
                    """).param("owner", owner).param("start", offset(start))
                    .param("end", offset(start.plusSeconds(1_800)))
                    .param("sha", sha(owner, start)).param("wait", offset(start.plusSeconds(1_800)))
                    .param("deadline", offset(start.plusSeconds(3_600)))
                    .param("terminalAt", offset(terminalAt)).param("mission", missionId)
                    .query(Long.class).single();
            long snapshot = jdbc.sql("""
                    INSERT INTO run_distance_analysis_snapshot (
                        source_session_id, owner_user_id, source_run_type,
                        source_device_type, source_finish_schema_version,
                        source_finish_sha256, snapshot_contract_version, source,
                        unit, status, reason, canonical_metres
                    ) SELECT session_id, user_id, type, device_type,
                             finish_payload_schema_version, finish_payload_sha256,
                             'RCV2-DISTANCE-SNAPSHOT-001', 'ROUTE_DERIVED',
                             'METRES', 'AVAILABLE', 'NONE', :metres
                    FROM run_session WHERE session_id=:session
                    RETURNING analysis_snapshot_id
                    """).param("metres", metres).param("session", session)
                    .query(Long.class).single();
            return new Run(session, snapshot);
        }

        private long unfinishedBoundRun(long owner, long missionId) {
            return jdbc.sql("""
                    INSERT INTO run_session (
                        user_id, type, device_type,
                        coaching_generation_lane,
                        coaching_selection_policy_version, coaching_selected_at,
                        coaching_binding_contract_version,
                        coaching_mission_at_start_id
                    ) VALUES (
                        :owner, 'NORMAL', 'PHONE',
                        'COACHING_V1', 'RCV2-COACHING-ADMISSION-001', clock_timestamp(),
                        'RCV2-COACHING-SESSION-BINDING-001', :mission
                    ) RETURNING session_id
                    """).param("owner", owner).param("mission", missionId)
                    .query(Long.class).single();
        }

        private void finishEmptyGpsThroughHttp(long owner, long session) throws Exception {
            DataSource dataSource = context.getBean(DataSource.class);
            NamedParameterJdbcTemplate named = new NamedParameterJdbcTemplate(dataSource);
            RunService service = new RunService(
                    new RunNativeRepository(named),
                    context.getBean(ObjectMapper.class),
                    ignored -> { }
            );
            DistanceSnapshotMaterializer materializer = new DistanceSnapshotMaterializer(
                    new DistanceSnapshotRepository(named)
            );
            DistanceSnapshotAfterCommitAdapter snapshots =
                    new DistanceSnapshotAfterCommitAdapter(
                            materializer,
                            new MissionEvaluationAfterSnapshotAdapter(
                                    context.getBean(MissionEvaluationService.class)
                            ),
                            ignored -> { }
                    );
            CurrentUser currentUser = mock(CurrentUser.class);
            when(currentUser.requireUserId()).thenReturn(owner);
            AiGenerationModeRouter router = mock(AiGenerationModeRouter.class);
            RunController controller = new RunController(
                    service,
                    router,
                    currentUser,
                    snapshots,
                    new ReflectionWaitStartAdapter(
                            new ReflectionWaitStarter(
                                    new JdbcRunReflectionRepository(jdbc)
                            )
                    )
            );
            MockMvc mvc = MockMvcBuilders.standaloneSetup(controller)
                    .setControllerAdvice(new CommonExceptionHandler())
                    .build();

            mvc.perform(post("/sessions/{sid}/finish", session)
                            .queryParam("userId", Long.toString(owner))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {
                                      "clientSecretKey": "empty-gps-fixture",
                                      "startTime": 1700000000000,
                                      "endTime": 1700000060000,
                                      "summary": {
                                        "totalSteps": null,
                                        "totalDistance": null,
                                        "totalCalories": null,
                                        "avgHeartRate": null,
                                        "duration": 60,
                                        "avgCadence": null,
                                        "avgPace": null,
                                        "elevation": null
                                      },
                                      "gpsPoints": [],
                                      "cadenceRecords": [],
                                      "heartRateRecords": []
                                    }
                                    """))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.code").value("COMMON_2000"));
        }

        private long countForSession(String table, long session) {
            return jdbc.sql("SELECT count(*) FROM " + table + " WHERE session_id=:session")
                    .param("session", session).query(Long.class).single();
        }

        private String scalarString(String sql, long session) {
            return jdbc.sql(sql).param("session", session).query(String.class).single();
        }

        private boolean summaryGpsDerivedValuesAreNull(long session) {
            return jdbc.sql("""
                    SELECT total_distance IS NULL
                       AND avg_pace IS NULL
                       AND elevation IS NULL
                    FROM run_session WHERE session_id=:session
                    """).param("session", session).query(Boolean.class).single();
        }

        private int duration(long session) {
            return jdbc.sql("SELECT duration FROM run_session WHERE session_id=:session")
                    .param("session", session).query(Integer.class).single();
        }

        private int inputSchema(long inputId) {
            return jdbc.sql("SELECT schema_version FROM ai_generation_input WHERE input_id=:input")
                    .param("input", inputId).query(Integer.class).single();
        }

        private CoachingGenerationJobCreationService creation(int maxAttempts) {
            return new CoachingGenerationJobCreationService(
                    jdbc,
                    context.getBean(CoachingInputRepository.class),
                    freezer,
                    context.getBean(CoachingSessionLaneService.class),
                    maxAttempts
            );
        }

        private void copyFrozenInput(long session) {
            jdbc.sql("DROP TABLE IF EXISTS coaching_input_candidate_base").update();
            jdbc.sql("""
                    CREATE TABLE coaching_input_candidate_base AS
                    SELECT * FROM ai_generation_input
                    WHERE session_id = :session AND input_kind = 'RUN_COACHING_V1'
                    """).param("session", session).update();
        }

        private void assertCandidateRejected(String mutation) {
            jdbc.sql("DROP TABLE IF EXISTS coaching_input_candidate").update();
            jdbc.sql("""
                    CREATE TABLE coaching_input_candidate AS
                    SELECT * FROM coaching_input_candidate_base
                    """).update();
            jdbc.sql("DELETE FROM ai_generation_input WHERE session_id = ("
                    + "SELECT session_id FROM coaching_input_candidate LIMIT 1)").update();
            jdbc.sql(mutation).update();
            assertThrows(DataAccessException.class, () -> jdbc.sql("""
                    INSERT INTO ai_generation_input OVERRIDING SYSTEM VALUE
                    SELECT * FROM coaching_input_candidate
                    """).update());
            jdbc.sql("""
                    INSERT INTO ai_generation_input OVERRIDING SYSTEM VALUE
                    SELECT * FROM coaching_input_candidate_base
                    """).update();
            jdbc.sql("DELETE FROM coaching_input_candidate").update();
        }

        private long inputCount(long session) {
            return jdbc.sql("SELECT count(*) FROM ai_generation_input WHERE session_id = :session")
                    .param("session", session).query(Long.class).single();
        }

        private long coachingJob(long owner, long session, long input, int maxAttempts) {
            return jdbc.sql("""
                    INSERT INTO ai_generation_job (
                        user_id, session_id, input_id, job_type, state, max_attempts
                    ) VALUES (
                        :owner, :session, :input, 'RUN_COACHING_V1', 'PENDING', :maxAttempts
                    ) RETURNING job_id
                    """)
                    .param("owner", owner)
                    .param("session", session)
                    .param("input", input)
                    .param("maxAttempts", maxAttempts)
                    .query(Long.class)
                    .single();
        }

        private long activeMission(long owner, long session, long input, long targetMetres) {
            long job = proposalResult(owner, session, input, targetMetres);
            return insertMission(owner, job, null, "ACCEPT", targetMetres);
        }

        private long proposalResult(long owner, long session, long input, long targetMetres) {
            long job = coachingJob(owner, session, input, 1);
            jdbc.sql("""
                    UPDATE ai_generation_job
                    SET state = 'SUCCEEDED', completed_at = clock_timestamp()
                    WHERE job_id = :jobId
                    """).param("jobId", job).update();
            String proposal = """
                    {"metric":"DISTANCE","operator":"GTE","unit":"METRES",
                     "targetMetres":%d,"reason":"fixture",
                     "evidenceRefs":["CURRENT_DISTANCE_OUTCOME"]}
                    """.formatted(targetMetres);
            jdbc.sql("""
                    INSERT INTO run_coaching_generation_result (
                        job_id, input_id, output_schema_version, result_kind,
                        report_text, report_evidence_refs, proposal,
                        latency_millis
                    ) VALUES (
                        :jobId, :inputId, 1, 'PROPOSAL', 'fixture',
                        '["CURRENT_DISTANCE_OUTCOME"]'::jsonb,
                        CAST(:proposal AS jsonb), 1
                    )
                    """).param("jobId", job).param("inputId", input)
                    .param("proposal", proposal).update();
            return job;
        }

        private long reportOnlyResult(long owner, long session, long input) {
            long job = coachingJob(owner, session, input, 1);
            jdbc.sql("""
                    UPDATE ai_generation_job
                    SET state = 'SUCCEEDED', completed_at = clock_timestamp()
                    WHERE job_id = :jobId
                    """).param("jobId", job).update();
            jdbc.sql("""
                    INSERT INTO run_coaching_generation_result (
                        job_id, input_id, output_schema_version, result_kind,
                        report_text, report_evidence_refs, proposal,
                        report_only_reason, latency_millis
                    ) VALUES (
                        :jobId, :inputId, 1, 'REPORT_ONLY', 'fixture',
                        '["CURRENT_DISTANCE_OUTCOME"]'::jsonb,
                        NULL, 'NO_TARGET_ON_GRID', 1
                    )
                    """).param("jobId", job).param("inputId", input).update();
            return job;
        }

        private long insertMission(
                long owner,
                long job,
                Long sourceMission,
                String activationKind,
                long targetMetres
        ) {
            com.runningcity.report.coaching.mission.CoachingMissionCriteria criteria =
                    com.runningcity.report.coaching.mission.CoachingMissionCriteria.distance(targetMetres);
            return jdbc.sql("""
                    INSERT INTO run_coaching_mission (
                        owner_user_id, activation_result_job_id, activation_session_id,
                        activation_origin, source_mission_id, activation_kind,
                        criteria_version, criteria_sha256, metric, operator, unit,
                        target_metres, status
                    ) VALUES (
                        :owner, :jobId, :session, 'PROPOSAL_DECISION', :sourceMission,
                        :activationKind, :version, :sha,
                        'DISTANCE', 'GTE', 'METRES', :target, 'ACTIVE'
                    ) RETURNING mission_id
                    """).param("owner", owner).param("jobId", job)
                    .param("session", jdbc.sql("""
                            SELECT session_id FROM ai_generation_job WHERE job_id = :jobId
                            """).param("jobId", job).query(Long.class).single())
                    .param("sourceMission", sourceMission)
                    .param("activationKind", activationKind)
                    .param("version", criteria.version()).param("sha", criteria.sha256())
                    .param("target", targetMetres).query(Long.class).single();
        }

        private CoachingProposalDecisionService decisionService() {
            return context.getBean(CoachingProposalDecisionService.class);
        }

        private CoachingResultService resultService() {
            return context.getBean(CoachingResultService.class);
        }

        private CoachingResultSeenService seenService() {
            return context.getBean(CoachingResultSeenService.class);
        }

        private ReportOnlyMaintainService reportOnlyMaintainService() {
            return context.getBean(ReportOnlyMaintainService.class);
        }

        private long concurrentReportMaintain(
                long owner,
                long session,
                CountDownLatch ready,
                CountDownLatch start
        ) {
            ready.countDown();
            await(start);
            return reportOnlyMaintainService().maintain(owner, session).missionId();
        }

        private void concurrentSeen(
                long owner,
                long session,
                CountDownLatch ready,
                CountDownLatch start
        ) {
            ready.countDown();
            await(start);
            seenService().markSeen(owner, session);
        }

        private long seenCount(long sessionId) {
            return jdbc.sql("""
                    SELECT count(*) FROM run_coaching_result_seen
                    WHERE session_id = :sessionId
                    """).param("sessionId", sessionId).query(Long.class).single();
        }

        private long reportMaintainCount(long sessionId) {
            return jdbc.sql("""
                    SELECT count(*) FROM run_coaching_report_only_maintain_action
                    WHERE session_id = :sessionId
                    """).param("sessionId", sessionId).query(Long.class).single();
        }

        private CoachingProposalDecisionRequest decision(
                CoachingProposalDecisionType type,
                Long expectedActiveMissionId
        ) {
            return new CoachingProposalDecisionRequest(
                    type, expectedActiveMissionId,
                    CoachingProposalDecisionRequest.ProfileSync.NONE
            );
        }

        private void concurrentDecision(
                long owner,
                long session,
                long expectedActiveMissionId,
                CountDownLatch ready,
                CountDownLatch start
        ) {
            ready.countDown();
            await(start);
            decisionService().decide(
                    owner, session,
                    decision(CoachingProposalDecisionType.ACCEPT, expectedActiveMissionId)
            );
        }

        private String racingDecision(
                long owner,
                long session,
                CoachingProposalDecisionType type,
                CountDownLatch ready,
                CountDownLatch start
        ) {
            ready.countDown();
            await(start);
            try {
                decisionService().decide(owner, session, decision(type, null));
                return "OK";
            } catch (BaseException conflict) {
                return ((CoachingDecisionResponseCode) conflict.getResponseCode()).name();
            }
        }

        private void completeMission(long missionId, long sessionId) {
            jdbc.sql("""
                    UPDATE run_coaching_mission
                    SET status = 'COMPLETED', terminal_at = clock_timestamp(),
                        completed_by_session_id = :sessionId
                    WHERE mission_id = :missionId AND status = 'ACTIVE'
                    """).param("sessionId", sessionId).param("missionId", missionId).update();
        }

        private long decisionCount(long sessionId) {
            return jdbc.sql("""
                    SELECT count(*) FROM run_coaching_proposal_decision
                    WHERE session_id = :sessionId
                    """).param("sessionId", sessionId).query(Long.class).single();
        }

        private long activeMissionCount(long owner) {
            return jdbc.sql("""
                    SELECT count(*) FROM run_coaching_mission
                    WHERE owner_user_id = :owner AND status = 'ACTIVE'
                    """).param("owner", owner).query(Long.class).single();
        }

        private long missionCount(long owner) {
            return jdbc.sql("""
                    SELECT count(*) FROM run_coaching_mission
                    WHERE owner_user_id = :owner
                    """).param("owner", owner).query(Long.class).single();
        }

        private String missionStatus(long missionId) {
            return jdbc.sql("SELECT status FROM run_coaching_mission WHERE mission_id = :missionId")
                    .param("missionId", missionId).query(String.class).single();
        }

        private long missionTarget(long missionId) {
            return jdbc.sql("""
                    SELECT target_metres FROM run_coaching_mission WHERE mission_id = :missionId
                    """).param("missionId", missionId).query(Long.class).single();
        }

        private Long missionSource(long missionId) {
            return jdbc.sql("""
                    SELECT source_mission_id FROM run_coaching_mission WHERE mission_id = :missionId
                    """).param("missionId", missionId).query(Long.class).optional().orElse(null);
        }

        private long missionSourceCount(long inputId) {
            return jdbc.sql("""
                    SELECT count(*) FROM run_coaching_input_mission_source
                    WHERE input_id = :inputId
                    """).param("inputId", inputId).query(Long.class).single();
        }

        private long legacyPendingJob(long owner, long session) {
            String payload = """
                    {"total_distance_m":3000,"duration_s":1800,
                     "avg_pace_s_per_km":600,"avg_heart_rate_bpm":null,
                     "elevation_gain_m":0,"fitness_level":"BEGINNER",
                     "target_distance_km":5,"resting_heart_rate_bpm":null}
                    """;
            long input = jdbc.sql("""
                    INSERT INTO ai_generation_input (
                        user_id, session_id, input_kind, schema_version,
                        canonical_payload, canonical_sha256
                    ) VALUES (:owner, :session, 'V1_REPORT_COMPAT', 1,
                              CAST(:payload AS jsonb), :sha)
                    RETURNING input_id
                    """)
                    .param("owner", owner)
                    .param("session", session)
                    .param("payload", payload)
                    .param("sha", "e".repeat(64))
                    .query(Long.class)
                    .single();
            return jdbc.sql("""
                    INSERT INTO ai_generation_job (
                        user_id, session_id, input_id, job_type, state, max_attempts
                    ) VALUES (:owner, :session, :input,
                              'RUN_REPORT_COMPAT', 'PENDING', 2)
                    RETURNING job_id
                    """)
                    .param("owner", owner)
                    .param("session", session)
                    .param("input", input)
                    .query(Long.class)
                    .single();
        }

        private void retryable(long session, int attemptCount, int maxAttempts, String interval) {
            jdbc.sql("""
                    UPDATE ai_generation_job
                       SET state = 'FAILED_RETRYABLE',
                           attempt_count = :attemptCount,
                           max_attempts = :maxAttempts,
                           next_attempt_at = CURRENT_TIMESTAMP + CAST(:interval AS interval),
                           last_error_code = 'PROVIDER_5XX',
                           lease_owner = NULL,
                           lease_expires_at = NULL,
                           completed_at = NULL
                     WHERE session_id = :session
                       AND job_type = 'RUN_COACHING_V1'
                    """)
                    .param("attemptCount", attemptCount)
                    .param("maxAttempts", maxAttempts)
                    .param("interval", interval)
                    .param("session", session)
                    .update();
        }

        private void retryableJob(long jobId) {
            jdbc.sql("""
                    UPDATE ai_generation_job
                    SET state = 'FAILED_RETRYABLE', attempt_count = 1,
                        max_attempts = 2,
                        next_attempt_at = CURRENT_TIMESTAMP - INTERVAL '1 second',
                        last_error_code = 'PROVIDER_5XX',
                        lease_owner = NULL, lease_expires_at = NULL,
                        completed_at = NULL
                    WHERE job_id = :jobId
                    """).param("jobId", jobId).update();
        }

        private void failedAttempt(long jobId, long inputId, int attemptNo) {
            jdbc.sql("""
                    INSERT INTO ai_generation_attempt (
                        job_id, input_id, attempt_no, input_schema_version,
                        input_sha256, worker_id, provider_call_count,
                        outcome, error_code, started_at, finished_at
                    )
                    SELECT :jobId, :inputId, :attemptNo, input.schema_version,
                           input.canonical_sha256, 'manual-retry-test', 0,
                           'FAILED_RETRYABLE', 'PROVIDER_5XX',
                           CURRENT_TIMESTAMP - INTERVAL '1 second', CURRENT_TIMESTAMP
                    FROM ai_generation_input input
                    WHERE input.input_id = :inputId
                    """)
                    .param("jobId", jobId)
                    .param("inputId", inputId)
                    .param("attemptNo", attemptNo)
                    .update();
        }

        private int transactionalRetry(
                PlatformTransactionManager transactionManager,
                CoachingStatusRepository repository,
                long owner,
                long session,
                CountDownLatch ready,
                CountDownLatch start
        ) {
            ready.countDown();
            await(start);
            return new TransactionTemplate(transactionManager).execute(
                    status -> repository.retryOwnedDue(owner, session)
            );
        }

        private String jobState(long jobId) {
            return jdbc.sql("SELECT state FROM ai_generation_job WHERE job_id = :jobId")
                    .param("jobId", jobId).query(String.class).single();
        }

        private void jobState(long jobId, String state) {
            jdbc.sql("""
                    UPDATE ai_generation_job
                       SET state = :state,
                           next_attempt_at = NULL,
                           lease_owner = CASE WHEN :state = 'PROCESSING'
                                              THEN 'state-test' ELSE NULL END,
                           lease_expires_at = CASE WHEN :state = 'PROCESSING'
                                                  THEN CURRENT_TIMESTAMP + INTERVAL '1 minute'
                                                  ELSE NULL END,
                           completed_at = CASE WHEN :state IN ('SUCCEEDED', 'FAILED_FINAL')
                                               THEN CURRENT_TIMESTAMP ELSE NULL END
                     WHERE job_id = :jobId
                    """)
                    .param("state", state).param("jobId", jobId).update();
        }

        private long jobInputId(long jobId) {
            return jdbc.sql("SELECT input_id FROM ai_generation_job WHERE job_id = :jobId")
                    .param("jobId", jobId).query(Long.class).single();
        }

        private int jobAttemptCount(long jobId) {
            return jdbc.sql("SELECT attempt_count FROM ai_generation_job WHERE job_id = :jobId")
                    .param("jobId", jobId).query(Integer.class).single();
        }

        private long attemptCount(long jobId) {
            return jdbc.sql("SELECT count(*) FROM ai_generation_attempt WHERE job_id = :jobId")
                    .param("jobId", jobId).query(Long.class).single();
        }

        private String anchorState(long session) {
            return jdbc.sql("""
                    SELECT prior_anchor_state FROM ai_generation_input
                    WHERE session_id = :session AND input_kind = 'RUN_COACHING_V1'
                    """).param("session", session).query(String.class).single();
        }

        private Long anchorMetres(long session) {
            return jdbc.sql("""
                    SELECT prior_anchor_distance_metres FROM ai_generation_input
                    WHERE session_id = :session AND input_kind = 'RUN_COACHING_V1'
                    """).param("session", session).query(Long.class).optional().orElse(null);
        }

        private boolean payloadTextMatchesJson(long session) {
            return jdbc.sql("""
                    SELECT canonical_payload_text::jsonb = canonical_payload
                    FROM ai_generation_input
                    WHERE session_id = :session AND input_kind = 'RUN_COACHING_V1'
                    """).param("session", session).query(Boolean.class).single();
        }

        private String canonicalText(long session) {
            return jdbc.sql("""
                    SELECT canonical_payload_text FROM ai_generation_input
                    WHERE session_id = :session AND input_kind = 'RUN_COACHING_V1'
                    """).param("session", session).query(String.class).single();
        }

        private String canonicalHash(long session) {
            return jdbc.sql("""
                    SELECT canonical_sha256 FROM ai_generation_input
                    WHERE session_id = :session AND input_kind = 'RUN_COACHING_V1'
                    """).param("session", session).query(String.class).single();
        }

        private void mutateInput(long session) {
            jdbc.sql("UPDATE ai_generation_input SET profile_goal_state = 'ALTERED' "
                    + "WHERE session_id = :session").param("session", session).update();
        }

        private void deleteSnapshot(long snapshot) {
            jdbc.sql("DELETE FROM run_distance_analysis_snapshot WHERE analysis_snapshot_id = :id")
                    .param("id", snapshot).update();
        }

        private void deleteSession(long session) {
            jdbc.sql("DELETE FROM run_session WHERE session_id = :session")
                    .param("session", session).update();
        }

        private void await(CountDownLatch latch) {
            try {
                if (!latch.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("test latch timeout");
                }
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("test latch interrupted", interrupted);
            }
        }

        @Override
        public void close() {
            jdbc.sql("DROP TABLE IF EXISTS coaching_input_candidate").update();
            jdbc.sql("DROP TABLE IF EXISTS coaching_input_candidate_base").update();
            for (long user : users) {
                long retainedEvaluationHistory = jdbc.sql("""
                        SELECT count(*) FROM run_session
                        WHERE user_id=:user
                          AND coaching_binding_contract_version=
                              'RCV2-COACHING-SESSION-BINDING-001'
                        """).param("user", user).query(Long.class).single();
                if (retainedEvaluationHistory > 0) {
                    continue;
                }
                jdbc.sql("DELETE FROM run_coaching_result_seen WHERE owner_user_id = :user")
                        .param("user", user).update();
                jdbc.sql("""
                        DELETE FROM run_coaching_report_only_maintain_action
                        WHERE owner_user_id = :user
                        """).param("user", user).update();
                jdbc.sql("DELETE FROM run_coaching_proposal_decision WHERE owner_user_id = :user")
                        .param("user", user).update();
                jdbc.sql("DELETE FROM run_coaching_input_mission_source WHERE owner_user_id = :user")
                        .param("user", user).update();
                jdbc.sql("DELETE FROM run_coaching_mission WHERE owner_user_id = :user")
                        .param("user", user).update();
                jdbc.sql("DELETE FROM ai_generation_job WHERE user_id = :user")
                        .param("user", user).update();
                jdbc.sql("DELETE FROM run_session WHERE user_id = :user")
                        .param("user", user).update();
                jdbc.sql("DELETE FROM users WHERE user_id = :user")
                        .param("user", user).update();
            }
            context.close();
        }

        private static OffsetDateTime offset(Instant value) {
            return value.atOffset(ZoneOffset.UTC);
        }

        private static String sha(long owner, Instant start) {
            String seed = Long.toHexString(owner) + Long.toHexString(start.getEpochSecond());
            return (seed + "0".repeat(64)).substring(0, 64);
        }
    }

    private record Run(long sessionId, long snapshotId) {
    }

    private static final class RejectingExecutor extends AbstractExecutorService {
        @Override
        public void shutdown() {
        }

        @Override
        public List<Runnable> shutdownNow() {
            return List.of();
        }

        @Override
        public boolean isShutdown() {
            return false;
        }

        @Override
        public boolean isTerminated() {
            return false;
        }

        @Override
        public boolean awaitTermination(long timeout, TimeUnit unit) {
            return true;
        }

        @Override
        public void execute(Runnable command) {
            throw new RejectedExecutionException("deterministic provider handoff rejection");
        }
    }

    private static final class FirstThenFixedClock extends Clock {
        private final Instant first;
        private final Instant later;
        private final AtomicInteger calls = new AtomicInteger();

        private FirstThenFixedClock(Instant first, Instant later) {
            this.first = first;
            this.later = later;
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            if (!ZoneOffset.UTC.equals(zone)) {
                throw new IllegalArgumentException("UTC only");
            }
            return this;
        }

        @Override
        public Instant instant() {
            return calls.getAndIncrement() == 0 ? first : later;
        }
    }

    private record SourceSet(
            long sourceSetId,
            long currentSessionId,
            long currentSnapshotId,
            Long anchorSnapshotId
    ) {
    }
}
