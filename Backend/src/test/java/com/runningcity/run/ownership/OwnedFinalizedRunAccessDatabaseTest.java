package com.runningcity.run.ownership;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.SQLException;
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

class OwnedFinalizedRunAccessDatabaseTest {
    @Test
    void readAndLockExposeOneAbsentOutcomeWithoutMutation() {
        Fixture fixture = fixture();
        long owner = fixture.user();
        long stranger = fixture.user();
        long finalized = fixture.session(owner, true);
        long incomplete = fixture.session(owner, false);
        String finalizedBefore = fixture.row(finalized);
        String incompleteBefore = fixture.row(incomplete);

        try {
            assertTrue(fixture.access.isOwnedFinalized(owner, finalized));
            assertFalse(fixture.access.isOwnedFinalized(stranger, finalized));
            assertFalse(fixture.access.isOwnedFinalized(owner, Long.MAX_VALUE));
            assertFalse(fixture.access.isOwnedFinalized(owner, incomplete));
            assertFalse(fixture.access.isOwnedFinalized(0, finalized));
            assertFalse(fixture.access.isOwnedFinalized(owner, -1));

            fixture.transaction.executeWithoutResult(status -> {
                assertTrue(fixture.access.lockOwnedFinalizedForMutation(owner, finalized));
                assertFalse(fixture.access.lockOwnedFinalizedForMutation(stranger, finalized));
                assertFalse(fixture.access.lockOwnedFinalizedForMutation(owner, Long.MAX_VALUE));
                assertFalse(fixture.access.lockOwnedFinalizedForMutation(owner, incomplete));
                assertFalse(fixture.access.lockOwnedFinalizedForMutation(0, finalized));
                assertFalse(fixture.access.lockOwnedFinalizedForMutation(owner, -1));
            });

            assertEquals(finalizedBefore, fixture.row(finalized));
            assertEquals(incompleteBefore, fixture.row(incomplete));
        } finally {
            fixture.cleanup(owner, stranger);
        }
    }

    @Test
    void mutationLockRequiresAnActiveWritableCallerTransaction() {
        Fixture fixture = fixture();
        long owner = fixture.user();
        long finalized = fixture.session(owner, true);

        try {
            assertThrows(
                    IllegalStateException.class,
                    () -> fixture.access.lockOwnedFinalizedForMutation(owner, finalized)
            );
            TransactionTemplate readOnly = new TransactionTemplate(fixture.transactionManager);
            readOnly.setReadOnly(true);
            assertThrows(
                    IllegalStateException.class,
                    () -> readOnly.executeWithoutResult(status ->
                            fixture.access.lockOwnedFinalizedForMutation(owner, finalized))
            );
            assertEquals(-1, fixture.totalStepsOrSentinel(finalized));
        } finally {
            fixture.cleanup(owner);
        }
    }

    @Test
    void parentLockBlocksCompetingUpdateUntilCallerTransactionEnds() throws Exception {
        Fixture fixture = fixture();
        long owner = fixture.user();
        long finalized = fixture.session(owner, true);
        CountDownLatch parentLocked = new CountDownLatch(1);
        CountDownLatch competitorFinished = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);

        try {
            Future<Boolean> holder = executor.submit(() -> fixture.transaction.execute(status -> {
                boolean locked = fixture.access.lockOwnedFinalizedForMutation(owner, finalized);
                parentLocked.countDown();
                await(competitorFinished, "competing update did not finish");
                return locked;
            }));
            Future<String> competitor = executor.submit(() -> {
                await(parentLocked, "parent lock was not acquired");
                try {
                    fixture.transaction.executeWithoutResult(status -> {
                        fixture.jdbc.sql("SET LOCAL lock_timeout = '500ms'").update();
                        fixture.jdbc.sql("""
                                UPDATE run_session
                                SET total_steps = 99
                                WHERE session_id = :sessionId
                                """).param("sessionId", finalized).update();
                    });
                    return "UPDATE_PASSED";
                } catch (DataAccessException expected) {
                    return sqlState(expected);
                } finally {
                    competitorFinished.countDown();
                }
            });

            assertEquals("55P03", competitor.get(10, TimeUnit.SECONDS));
            assertTrue(holder.get(10, TimeUnit.SECONDS));
            assertEquals(-1, fixture.totalStepsOrSentinel(finalized));
        } finally {
            competitorFinished.countDown();
            executor.shutdownNow();
            fixture.cleanup(owner);
        }
    }

    private Fixture fixture() {
        String url = System.getenv("AI_RECOVERY_DB_URL");
        Assumptions.assumeTrue(url != null, "run through tools/ai_recovery_db_contract.py");
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                url,
                System.getenv("AI_RECOVERY_DB_USER"),
                System.getenv("AI_RECOVERY_DB_PASSWORD")
        );
        DataSourceTransactionManager transactionManager =
                new DataSourceTransactionManager(dataSource);
        JdbcClient jdbc = JdbcClient.create(dataSource);
        return new Fixture(
                jdbc,
                transactionManager,
                new TransactionTemplate(transactionManager),
                new JdbcOwnedFinalizedRunAccess(jdbc)
        );
    }

    private static void await(CountDownLatch latch, String failure) {
        try {
            if (!latch.await(5, TimeUnit.SECONDS)) {
                throw new IllegalStateException(failure);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(failure, interrupted);
        }
    }

    private static String sqlState(Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof SQLException sqlException) {
                return sqlException.getSQLState();
            }
            current = current.getCause();
        }
        return "NO_SQL_STATE";
    }

    private record Fixture(
            JdbcClient jdbc,
            DataSourceTransactionManager transactionManager,
            TransactionTemplate transaction,
            JdbcOwnedFinalizedRunAccess access
    ) {
        long user() {
            return jdbc.sql("""
                    INSERT INTO users (email) VALUES (:email) RETURNING user_id
                    """).param("email", "owner-access-" + UUID.randomUUID()
                            + "@example.invalid").query(Long.class).single();
        }

        long session(long owner, boolean finalized) {
            return jdbc.sql("""
                    INSERT INTO run_session (
                        user_id, type, device_type, start_time, end_time
                    ) VALUES (
                        :owner, 'NORMAL', 'PHONE', CURRENT_TIMESTAMP - INTERVAL '1 minute',
                        CASE WHEN :finalized THEN CURRENT_TIMESTAMP ELSE NULL END
                    ) RETURNING session_id
                    """).param("owner", owner).param("finalized", finalized)
                    .query(Long.class).single();
        }

        String row(long sessionId) {
            return jdbc.sql("""
                    SELECT to_jsonb(session)::text
                    FROM run_session session
                    WHERE session_id = :sessionId
                    """).param("sessionId", sessionId).query(String.class).single();
        }

        int totalStepsOrSentinel(long sessionId) {
            return jdbc.sql("""
                    SELECT COALESCE(total_steps, -1)
                    FROM run_session
                    WHERE session_id = :sessionId
                    """).param("sessionId", sessionId).query(Integer.class).single();
        }

        void cleanup(long... users) {
            for (long user : users) {
                jdbc.sql("DELETE FROM run_session WHERE user_id = :userId")
                        .param("userId", user).update();
                jdbc.sql("DELETE FROM users WHERE user_id = :userId")
                        .param("userId", user).update();
            }
        }
    }
}
