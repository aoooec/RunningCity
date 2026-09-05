package com.runningcity.report.coaching.session;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.runningcity.global.exception.BaseException;
import com.runningcity.global.response.CommonResponseCode;
import com.runningcity.report.coaching.activation.CoachingAdmissionSelector;
import com.runningcity.run.dto.CreateSessionRequest;
import com.runningcity.run.exception.RunResponseCode;
import com.runningcity.run.port.RunCompletionJobPort;
import com.runningcity.run.repository.RunNativeRepository;
import com.runningcity.run.service.RunService;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

class CoachingActiveSessionDatabaseTest {
    @Test
    void concurrentSelectedCreateHasOneWinnerAndCancelIsTerminalIdempotent()
            throws Exception {
        DriverManagerDataSource dataSource = dataSource();
        JdbcClient jdbc = JdbcClient.create(dataSource);
        RunNativeRepository runs = new RunNativeRepository(
                new NamedParameterJdbcTemplate(dataSource)
        );
        TransactionTemplate transaction = new TransactionTemplate(
                new DataSourceTransactionManager(dataSource)
        );
        long owner = user(jdbc);
        long stranger = 0L;
        try {
        CoachingAdmissionSelector selector = (user, type, device) ->
                java.util.Optional.of(new CoachingAdmissionSelector.Selection(
                        "COACHING_V1", "RCV2-COACHING-ADMISSION-001"
                ));
        RunService runService = new RunService(
                runs, new ObjectMapper(), mock(RunCompletionJobPort.class), selector
        );
        CreateSessionRequest request = CreateSessionRequest.builder()
                .type("NORMAL").deviceType("PHONE").build();

        try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
            CountDownLatch ready = new CountDownLatch(2);
            CountDownLatch start = new CountDownLatch(1);
            Future<Object> first = executor.submit(() -> create(
                    transaction, runService, owner, request, ready, start
            ));
            Future<Object> second = executor.submit(() -> create(
                    transaction, runService, owner, request, ready, start
            ));
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            Object one = first.get(10, TimeUnit.SECONDS);
            Object two = second.get(10, TimeUnit.SECONDS);
            assertTrue((one instanceof Long) ^ (two instanceof Long));
            assertTrue((one instanceof BaseException) ^ (two instanceof BaseException));
            BaseException conflict = (BaseException) (one instanceof BaseException ? one : two);
            assertEquals(RunResponseCode.OPEN_COACHING_SESSION_EXISTS,
                    conflict.getResponseCode());
        }

        assertEquals(1L, countOpen(jdbc, owner));
        long sessionId = jdbc.sql("""
                SELECT session_id FROM run_session
                WHERE user_id=:owner AND coaching_generation_lane='COACHING_V1'
                  AND end_time IS NULL AND coaching_cancelled_at IS NULL
                """).param("owner", owner).query(Long.class).single();
        assertEquals("RCV2-COACHING-SESSION-BINDING-001", jdbc.sql("""
                SELECT coaching_binding_contract_version FROM run_session
                WHERE session_id=:session
                """).param("session", sessionId).query(String.class).single());

        CoachingActiveSessionRepository repository =
                new CoachingActiveSessionRepository(jdbc);
        CoachingActiveSessionService service = new CoachingActiveSessionService(repository);
        CancelCoachingSessionResponse firstCancel = transaction.execute(
                ignored -> service.cancel(owner, sessionId)
        );
        CancelCoachingSessionResponse retry = transaction.execute(
                ignored -> service.cancel(owner, sessionId)
        );
        assertFalse(firstCancel.noOp());
        assertTrue(retry.noOp());
        assertEquals(firstCancel.cancelledAt(), retry.cancelledAt());
        assertEquals(0L, countOpen(jdbc, owner));

        RunNativeRepository.FinishPersistenceOutcome cancelledFinish = transaction.execute(
                ignored -> runs.finishUpdateSession(
                        sessionId, owner, Instant.now().minusSeconds(60), Instant.now(),
                        10, 1000.0, 10, 100, 60, 160, 300, 1.0,
                        "[]", "[]", null, (short) 1, "a".repeat(64)
                )
        );
        assertEquals(RunNativeRepository.FinishPersistenceOutcome.CONFLICT, cancelledFinish);

        long next = transaction.execute(
                ignored -> runService.createSession(owner, request).getSessionId()
        );
        assertEquals(1L, countOpen(jdbc, owner));
        assertEquals(next, service.current(owner).session().sessionId());

        long strangerUser = user(jdbc);
        stranger = strangerUser;
        BaseException hidden = assertThrows(
                BaseException.class,
                () -> transaction.execute(ignored -> service.cancel(strangerUser, next))
        );
        assertEquals(CommonResponseCode.NOT_FOUND, hidden.getResponseCode());

        RunNativeRepository.FinishPersistenceOutcome finished = transaction.execute(
                ignored -> runs.finishUpdateSession(
                        next, owner, Instant.now().minusSeconds(60), Instant.now(),
                        10, 1000.0, 10, 100, 60, 160, 300, 1.0,
                        "[]", "[]", null, (short) 1, "b".repeat(64)
                )
        );
        assertEquals(RunNativeRepository.FinishPersistenceOutcome.FIRST_APPLIED, finished);
        BaseException finishedCancel = assertThrows(
                BaseException.class,
                () -> transaction.execute(ignored -> service.cancel(owner, next))
        );
        assertEquals(RunResponseCode.COACHING_SESSION_TERMINAL_CONFLICT,
                finishedCancel.getResponseCode());

        long legacyOne = runs.createSession(owner, "ENTRY", "PHONE", null);
        long legacyTwo = runs.createSession(owner, "NORMAL", "WATCH", null);
        assertTrue(legacyOne > 0 && legacyTwo > 0);
        assertEquals(0L, countOpen(jdbc, owner));
        } finally {
            jdbc.sql("DELETE FROM run_session WHERE user_id=:owner OR user_id=:stranger")
                    .param("owner", owner).param("stranger", stranger).update();
            jdbc.sql("DELETE FROM users WHERE user_id=:owner OR user_id=:stranger")
                    .param("owner", owner).param("stranger", stranger).update();
        }
    }

    private Object create(
            TransactionTemplate transaction, RunService service, long owner,
            CreateSessionRequest request, CountDownLatch ready, CountDownLatch start
    ) {
        ready.countDown();
        await(start);
        try {
            return transaction.execute(
                    ignored -> service.createSession(owner, request).getSessionId()
            );
        } catch (BaseException conflict) {
            return conflict;
        }
    }

    private long countOpen(JdbcClient jdbc, long owner) {
        return jdbc.sql("""
                SELECT count(*) FROM run_session
                WHERE user_id=:owner AND coaching_generation_lane='COACHING_V1'
                  AND end_time IS NULL AND coaching_cancelled_at IS NULL
                """).param("owner", owner).query(Long.class).single();
    }

    private long user(JdbcClient jdbc) {
        return jdbc.sql("INSERT INTO users(email) VALUES(:email) RETURNING user_id")
                .param("email", "active-session-" + UUID.randomUUID() + "@example.invalid")
                .query(Long.class).single();
    }

    private void await(CountDownLatch latch) {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) throw new AssertionError("timeout");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        }
    }

    private DriverManagerDataSource dataSource() {
        String url = System.getenv("AI_RECOVERY_DB_URL");
        Assumptions.assumeTrue(url != null, "run through tools/ai_recovery_db_contract.py");
        return new DriverManagerDataSource(
                url,
                System.getenv("AI_RECOVERY_DB_USER"),
                System.getenv("AI_RECOVERY_DB_PASSWORD")
        );
    }
}
