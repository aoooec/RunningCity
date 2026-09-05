package com.runningcity.run.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.runningcity.global.exception.BaseException;
import com.runningcity.report.job.input.V1ReportCompatInputFactory;
import com.runningcity.report.job.service.AiJobCreationService;
import com.runningcity.run.dto.FinishRequest;
import com.runningcity.run.exception.RunResponseCode;
import com.runningcity.run.port.RunCompletionJobPort;
import com.runningcity.run.repository.RunNativeRepository;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RunFinishTerminalIdempotencyDatabaseTest {
    @Test
    void emptyGpsNullablePayloadFinishesAndIdenticalRetryIsANoOp() {
        Fixture fixture = fixture();
        long userId = fixture.insertUser(false);
        long sessionId = fixture.insertUnfinishedSession(userId);
        AtomicInteger completions = new AtomicInteger();
        RunService service = fixture.service(ignored -> completions.incrementAndGet());
        FinishRequest request = emptyGpsRequest("empty-first-transport-key");

        assertEquals(
                RunService.FinishSessionOutcome.FIRST_APPLIED,
                fixture.finish(service, userId, sessionId, request)
        );
        String accepted = fixture.snapshot(sessionId);
        request.setClientSecretKey("empty-retry-transport-key");
        assertEquals(
                RunService.FinishSessionOutcome.IDEMPOTENT_RETRY,
                fixture.finish(service, userId, sessionId, request)
        );

        assertEquals(accepted, fixture.snapshot(sessionId));
        assertEquals(1, completions.get());
        assertEquals(0L, fixture.count("gps_points", sessionId));
        assertEquals(0L, fixture.count("run_route", sessionId));
        assertEquals(60, fixture.duration(sessionId));
        assertTrue(fixture.summaryGpsDerivedValuesAreNull(sessionId));
    }

    @Test
    void identicalSequentialRetryReturnsSuccessOnceAndNeverMutatesAgain() {
        Fixture fixture = fixture();
        long userId = fixture.insertUser(false);
        long sessionId = fixture.insertUnfinishedSession(userId);
        AtomicInteger completions = new AtomicInteger();
        RunService service = fixture.service(ignored -> completions.incrementAndGet());
        FinishRequest request = request(1111.0, "first-transport-key");

        RunService.FinishSessionOutcome first = fixture.finish(service, userId, sessionId, request);
        String accepted = fixture.snapshot(sessionId);
        request.setClientSecretKey("retry-transport-key");
        RunService.FinishSessionOutcome retry = fixture.finish(service, userId, sessionId, request);

        assertEquals(RunService.FinishSessionOutcome.FIRST_APPLIED, first);
        assertEquals(RunService.FinishSessionOutcome.IDEMPOTENT_RETRY, retry);
        assertEquals(accepted, fixture.snapshot(sessionId));
        assertEquals(1, completions.get());
        assertEquals(2L, fixture.count("gps_points", sessionId));
        assertEquals(1, fixture.finishVersion(sessionId));
        assertTrue(fixture.finishHash(sessionId).matches("[0-9a-f]{64}"));
    }

    @Test
    void differentSequentialRetryReturnsStableConflictWithoutMutation() {
        Fixture fixture = fixture();
        long userId = fixture.insertUser(false);
        long sessionId = fixture.insertUnfinishedSession(userId);
        AtomicInteger completions = new AtomicInteger();
        RunService service = fixture.service(ignored -> completions.incrementAndGet());

        fixture.finish(service, userId, sessionId, request(1111.0, "accepted"));
        String accepted = fixture.snapshot(sessionId);

        BaseException failure = assertThrows(
                BaseException.class,
                () -> fixture.finish(service, userId, sessionId, request(2222.0, "changed"))
        );

        assertEquals(RunResponseCode.SESSION_FINALIZED, failure.getResponseCode());
        assertEquals(accepted, fixture.snapshot(sessionId));
        assertEquals(1111.0, fixture.distance(sessionId));
        assertEquals(1, completions.get());
    }

    @Test
    void legacyFinalizedRowAlwaysConflictsAndRemainsUntouched() {
        Fixture fixture = fixture();
        long userId = fixture.insertUser(false);
        long sessionId = fixture.insertLegacyFinalizedSession(userId, 333.0);
        AtomicInteger completions = new AtomicInteger();
        RunService service = fixture.service(ignored -> completions.incrementAndGet());
        String before = fixture.snapshot(sessionId);

        BaseException failure = assertThrows(
                BaseException.class,
                () -> fixture.finish(service, userId, sessionId, request(333.0, "legacy"))
        );

        assertEquals(RunResponseCode.SESSION_FINALIZED, failure.getResponseCode());
        assertEquals(before, fixture.snapshot(sessionId));
        assertEquals(0, completions.get());
    }

    @Test
    void identicalConcurrentRetryAppliesExactlyOnceAndBothSucceed() throws Exception {
        Fixture fixture = fixture();
        long userId = fixture.insertUser(false);
        long sessionId = fixture.insertUnfinishedSession(userId);
        AtomicInteger completions = new AtomicInteger();
        RunService service = fixture.service(ignored -> completions.incrementAndGet());

        Attempt first;
        Attempt second;
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            Future<Attempt> a = executor.submit(() -> concurrentFinish(
                    fixture, service, userId, sessionId,
                    request(4444.0, "concurrent-a"), ready, start
            ));
            Future<Attempt> b = executor.submit(() -> concurrentFinish(
                    fixture, service, userId, sessionId,
                    request(4444.0, "concurrent-b"), ready, start
            ));
            ready.await();
            start.countDown();
            first = a.get();
            second = b.get();
        }

        assertEquals(2, List.of(first, second).stream().filter(Attempt::success).count());
        assertEquals(1, List.of(first, second).stream()
                .filter(value -> value.outcome() == RunService.FinishSessionOutcome.FIRST_APPLIED)
                .count());
        assertEquals(1, List.of(first, second).stream()
                .filter(value -> value.outcome() == RunService.FinishSessionOutcome.IDEMPOTENT_RETRY)
                .count());
        assertEquals(1, completions.get());
        assertEquals(2L, fixture.count("gps_points", sessionId));
        assertEquals(4444.0, fixture.distance(sessionId));
    }

    @Test
    void differentConcurrentRetryHasOneWinnerAndOneConflict() throws Exception {
        Fixture fixture = fixture();
        long userId = fixture.insertUser(false);
        long sessionId = fixture.insertUnfinishedSession(userId);
        AtomicInteger completions = new AtomicInteger();
        RunService service = fixture.service(ignored -> completions.incrementAndGet());

        Attempt first;
        Attempt second;
        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            Future<Attempt> a = executor.submit(() -> concurrentFinish(
                    fixture, service, userId, sessionId,
                    request(5555.0, "different-a"), ready, start
            ));
            Future<Attempt> b = executor.submit(() -> concurrentFinish(
                    fixture, service, userId, sessionId,
                    request(6666.0, "different-b"), ready, start
            ));
            ready.await();
            start.countDown();
            first = a.get();
            second = b.get();
        }

        List<Attempt> attempts = List.of(first, second);
        Attempt winner = attempts.stream().filter(Attempt::success).findFirst().orElseThrow();
        Attempt loser = attempts.stream().filter(value -> !value.success()).findFirst().orElseThrow();
        assertEquals(RunService.FinishSessionOutcome.FIRST_APPLIED, winner.outcome());
        assertEquals(RunResponseCode.SESSION_FINALIZED, loser.failureCode());
        assertEquals(winner.distance(), fixture.distance(sessionId));
        assertEquals(1, completions.get());
        assertEquals(2L, fixture.count("gps_points", sessionId));
    }

    @Test
    void rejectedRefinishCannotDivergeCurrentSummaryFromFrozenAiInput() {
        Fixture fixture = fixture();
        long userId = fixture.insertUser(true);
        long sessionId = fixture.insertUnfinishedSession(userId);
        AiJobCreationService completion = new AiJobCreationService(
                fixture.jdbc,
                new V1ReportCompatInputFactory(),
                3
        );
        RunService service = fixture.service(completion);

        fixture.finish(service, userId, sessionId, request(7777.0, "ai-accepted"));
        String accepted = fixture.snapshot(sessionId);
        BaseException failure = assertThrows(
                BaseException.class,
                () -> fixture.finish(service, userId, sessionId, request(8888.0, "ai-changed"))
        );

        assertEquals(RunResponseCode.SESSION_FINALIZED, failure.getResponseCode());
        assertEquals(accepted, fixture.snapshot(sessionId));
        assertEquals(7777.0, fixture.distance(sessionId));
        assertEquals(1L, fixture.count("ai_generation_input", sessionId));
        assertEquals(1L, fixture.count("ai_generation_job", sessionId));
        assertTrue(fixture.aiPayload(sessionId).contains("\"total_distance_m\": 7777"));
    }

    @Test
    void oneGpsPointIsPreservedButCannotCreateRouteDerivedSummary() {
        Fixture fixture = fixture();
        long userId = fixture.insertUser(false);
        long sessionId = fixture.insertUnfinishedSession(userId);
        AtomicInteger completions = new AtomicInteger();
        RunService service = fixture.service(ignored -> completions.incrementAndGet());
        FinishRequest request = request(1234.0, "one-point");
        request.setGpsPoints(List.of(request.getGpsPoints().getFirst()));

        assertEquals(
                RunService.FinishSessionOutcome.FIRST_APPLIED,
                fixture.finish(service, userId, sessionId, request)
        );

        assertEquals(1L, fixture.count("gps_points", sessionId));
        assertEquals(0L, fixture.count("run_route", sessionId));
        assertTrue(fixture.summaryGpsDerivedValuesAreNull(sessionId));
        assertEquals(1, completions.get());
    }

    @Test
    void migrationConstraintsAllowLegacyNullsAndRejectInvalidFingerprintShapes() {
        Fixture fixture = fixture();
        long userId = fixture.insertUser(false);
        fixture.insertLegacyFinalizedSession(userId, 1.0);

        assertThrows(DataIntegrityViolationException.class, () -> fixture.jdbc.sql("""
                INSERT INTO run_session (
                    user_id, type, device_type, end_time, finish_payload_sha256
                ) VALUES (:userId, 'NORMAL', 'PHONE', CURRENT_TIMESTAMP, :sha)
                """).param("userId", userId).param("sha", "a".repeat(64)).update());
        assertThrows(DataIntegrityViolationException.class, () -> fixture.jdbc.sql("""
                INSERT INTO run_session (
                    user_id, type, device_type, end_time,
                    finish_payload_schema_version, finish_payload_sha256
                ) VALUES (:userId, 'NORMAL', 'PHONE', CURRENT_TIMESTAMP, 2, :sha)
                """).param("userId", userId).param("sha", "a".repeat(64)).update());
        assertThrows(DataIntegrityViolationException.class, () -> fixture.jdbc.sql("""
                INSERT INTO run_session (
                    user_id, type, device_type, end_time,
                    finish_payload_schema_version, finish_payload_sha256
                ) VALUES (:userId, 'NORMAL', 'PHONE', CURRENT_TIMESTAMP, 1, :sha)
                """).param("userId", userId).param("sha", "A".repeat(64)).update());
        assertThrows(DataIntegrityViolationException.class, () -> fixture.jdbc.sql("""
                INSERT INTO run_session (
                    user_id, type, device_type,
                    finish_payload_schema_version, finish_payload_sha256
                ) VALUES (:userId, 'NORMAL', 'PHONE', 1, :sha)
                """).param("userId", userId).param("sha", "a".repeat(64)).update());
    }

    private Attempt concurrentFinish(
            Fixture fixture,
            RunService service,
            long userId,
            long sessionId,
            FinishRequest request,
            CountDownLatch ready,
            CountDownLatch start
    ) throws InterruptedException {
        ready.countDown();
        start.await();
        double distance = request.getSummary().getTotalDistance();
        try {
            return new Attempt(
                    distance,
                    fixture.finish(service, userId, sessionId, request),
                    null
            );
        } catch (BaseException failure) {
            return new Attempt(distance, null, (RunResponseCode) failure.getResponseCode());
        }
    }

    private FinishRequest request(double distance, String clientKey) {
        return FinishRequest.builder()
                .clientSecretKey(clientKey)
                .startTime(1_700_000_000_000L)
                .endTime(1_700_000_060_000L)
                .summary(FinishRequest.Summary.builder()
                        .totalSteps(1000)
                        .totalDistance(distance)
                        .totalCalories(100)
                        .avgHeartRate(140)
                        .duration(60)
                        .avgCadence(170)
                        .avgPace(360)
                        .elevation(10.0)
                        .build())
                .gpsPoints(List.of(
                        FinishRequest.GpsPoint.builder()
                                .seq(1)
                                .latitude(37.0)
                                .longitude(127.0)
                                .altitude(null)
                                .speed(null)
                                .createdAt(1_700_000_000_000L)
                                .build(),
                        FinishRequest.GpsPoint.builder()
                                .seq(2)
                                .latitude(37.001)
                                .longitude(127.0)
                                .altitude(null)
                                .speed(null)
                                .createdAt(1_700_000_001_000L)
                                .build()
                ))
                .cadenceRecords(List.of())
                .heartRateRecords(List.of())
                .build();
    }

    private FinishRequest emptyGpsRequest(String clientKey) {
        return FinishRequest.builder()
                .clientSecretKey(clientKey)
                .startTime(1_700_000_000_000L)
                .endTime(1_700_000_060_000L)
                .summary(FinishRequest.Summary.builder()
                        .duration(60)
                        .build())
                .gpsPoints(List.of())
                .cadenceRecords(List.of())
                .heartRateRecords(List.of())
                .build();
    }

    private Fixture fixture() {
        String url = System.getenv("AI_RECOVERY_DB_URL");
        Assumptions.assumeTrue(url != null, "run through tools/ai_recovery_db_contract.py");
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                url,
                System.getenv("AI_RECOVERY_DB_USER"),
                System.getenv("AI_RECOVERY_DB_PASSWORD")
        );
        return new Fixture(dataSource);
    }

    private record Attempt(
            double distance,
            RunService.FinishSessionOutcome outcome,
            RunResponseCode failureCode
    ) {
        private boolean success() {
            return outcome != null;
        }
    }

    private static final class Fixture {
        private final NamedParameterJdbcTemplate named;
        private final JdbcClient jdbc;
        private final TransactionTemplate transaction;

        private Fixture(DriverManagerDataSource dataSource) {
            named = new NamedParameterJdbcTemplate(dataSource);
            jdbc = JdbcClient.create(dataSource);
            transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        }

        private RunService service(RunCompletionJobPort completion) {
            return new RunService(new RunNativeRepository(named), new ObjectMapper(), completion);
        }

        private RunService.FinishSessionOutcome finish(
                RunService service,
                long userId,
                long sessionId,
                FinishRequest request
        ) {
            return transaction.execute(status -> service.finishSession(userId, sessionId, request));
        }

        private long insertUser(boolean withPreference) {
            long userId = jdbc.sql("""
                    INSERT INTO users (email) VALUES (:email) RETURNING user_id
                    """).param("email", "finish-terminal-" + UUID.randomUUID() + "@example.invalid")
                    .query(Long.class).single();
            if (withPreference) {
                jdbc.sql("""
                        INSERT INTO user_preferences (
                            user_id, has_running_history, fitness_level,
                            target_distance_km, resting_heart_rate, has_smart_watch
                        ) VALUES (:userId, true, 'INTERMEDIATE', 10, 58, false)
                        """).param("userId", userId).update();
            }
            return userId;
        }

        private long insertUnfinishedSession(long userId) {
            return jdbc.sql("""
                    INSERT INTO run_session (user_id, type, device_type)
                    VALUES (:userId, 'NORMAL', 'PHONE')
                    RETURNING session_id
                    """).param("userId", userId).query(Long.class).single();
        }

        private long insertLegacyFinalizedSession(long userId, double distance) {
            return jdbc.sql("""
                    INSERT INTO run_session (
                        user_id, type, device_type, start_time, end_time, total_distance
                    ) VALUES (
                        :userId, 'NORMAL', 'PHONE',
                        CURRENT_TIMESTAMP - INTERVAL '1 minute', CURRENT_TIMESTAMP, :distance
                    ) RETURNING session_id
                    """).param("userId", userId).param("distance", distance)
                    .query(Long.class).single();
        }

        private String snapshot(long sessionId) {
            return jdbc.sql("""
                    SELECT jsonb_build_object(
                        'start', start_time,
                        'end', end_time,
                        'distance', total_distance,
                        'version', finish_payload_schema_version,
                        'sha', finish_payload_sha256,
                        'client_key', client_secret_key,
                        'gps', (SELECT count(*) FROM gps_points
                                WHERE session_id = run_session.session_id),
                        'route', (SELECT count(*) FROM run_route
                                  WHERE session_id = run_session.session_id),
                        'input', (SELECT count(*) FROM ai_generation_input
                                  WHERE session_id = run_session.session_id),
                        'job', (SELECT count(*) FROM ai_generation_job
                                WHERE session_id = run_session.session_id)
                    )::text
                    FROM run_session WHERE session_id = :sessionId
                    """).param("sessionId", sessionId).query(String.class).single();
        }

        private long count(String table, long sessionId) {
            return jdbc.sql("SELECT count(*) FROM " + table + " WHERE session_id = :sessionId")
                    .param("sessionId", sessionId).query(Long.class).single();
        }

        private double distance(long sessionId) {
            return jdbc.sql("""
                    SELECT total_distance FROM run_session WHERE session_id = :sessionId
                    """).param("sessionId", sessionId).query(Double.class).single();
        }

        private int duration(long sessionId) {
            return jdbc.sql("SELECT duration FROM run_session WHERE session_id = :sessionId")
                    .param("sessionId", sessionId).query(Integer.class).single();
        }

        private boolean summaryGpsDerivedValuesAreNull(long sessionId) {
            return jdbc.sql("""
                    SELECT total_distance IS NULL
                       AND avg_pace IS NULL
                       AND elevation IS NULL
                    FROM run_session WHERE session_id = :sessionId
                    """).param("sessionId", sessionId).query(Boolean.class).single();
        }

        private int finishVersion(long sessionId) {
            return jdbc.sql("""
                    SELECT finish_payload_schema_version FROM run_session
                    WHERE session_id = :sessionId
                    """).param("sessionId", sessionId).query(Integer.class).single();
        }

        private String finishHash(long sessionId) {
            return jdbc.sql("""
                    SELECT finish_payload_sha256 FROM run_session WHERE session_id = :sessionId
                    """).param("sessionId", sessionId).query(String.class).single();
        }

        private String aiPayload(long sessionId) {
            return jdbc.sql("""
                    SELECT canonical_payload::text FROM ai_generation_input
                    WHERE session_id = :sessionId
                    """).param("sessionId", sessionId).query(String.class).single();
        }
    }
}
