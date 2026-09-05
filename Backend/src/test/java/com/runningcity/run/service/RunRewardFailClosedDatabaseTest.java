package com.runningcity.run.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.runningcity.global.exception.BaseException;
import com.runningcity.run.dto.FinishRequest;
import com.runningcity.run.exception.RunResponseCode;
import com.runningcity.run.port.RunCompletionJobPort;
import com.runningcity.run.repository.RunNativeRepository;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class RunRewardFailClosedDatabaseTest {
    @Test
    void everyRejectedRewardShapeLeavesRunUserRouteAndAiStateUnchanged() {
        Fixture fixture = fixture();
        long userId = fixture.insertUser(101, 202);
        long sessionId = fixture.insertSession(userId);
        String before = fixture.snapshot(sessionId);
        RunCompletionJobPort completion = mock(RunCompletionJobPort.class);
        RunService service = fixture.service(completion);

        List<FinishRequest.Rewards> rejected = List.of(
                new FinishRequest.Rewards(),
                FinishRequest.Rewards.builder().exp(0L).credit(0L).build(),
                FinishRequest.Rewards.builder().exp(800L).credit(40L).build()
        );
        for (FinishRequest.Rewards rewards : rejected) {
            BaseException failure = assertThrows(
                    BaseException.class,
                    () -> service.finishSession(
                            userId, sessionId, request(rewards, 1111.0)
                    )
            );
            assertEquals(
                    RunResponseCode.CLIENT_REWARDS_NOT_ALLOWED,
                    failure.getResponseCode()
            );
            assertEquals(before, fixture.snapshot(sessionId));
        }

        verifyNoInteractions(completion);
    }

    @Test
    void nullRewardOwnerFinishSucceedsWithoutRewardOrUserTotalMutation() {
        Fixture fixture = fixture();
        long userId = fixture.insertUser(303, 404);
        long sessionId = fixture.insertSession(userId);
        RunCompletionJobPort completion = mock(RunCompletionJobPort.class);

        fixture.service(completion).finishSession(
                userId, sessionId, request(null, 2222.0)
        );

        assertEquals(2222.0, fixture.doubleValue(
                "SELECT total_distance FROM run_session WHERE session_id = :sessionId",
                sessionId
        ));
        assertEquals(2L, fixture.longValue(
                "SELECT count(*) FROM gps_points WHERE session_id = :sessionId",
                sessionId
        ));
        assertEquals(1L, fixture.longValue(
                "SELECT count(*) FROM run_route WHERE session_id = :sessionId",
                sessionId
        ));
        assertTrue(fixture.booleanValue(
                "SELECT rewards_meta IS NULL FROM run_session WHERE session_id = :sessionId",
                sessionId
        ));
        assertEquals(303L, fixture.longValue(
                "SELECT total_exp FROM users WHERE user_id = :sessionId", userId
        ));
        assertEquals(404L, fixture.longValue(
                "SELECT total_credit FROM users WHERE user_id = :sessionId", userId
        ));
        verify(completion).onFinishedPhoneRun(sessionId);
    }

    private FinishRequest request(FinishRequest.Rewards rewards, double distance) {
        return FinishRequest.builder()
                .startTime(1_700_000_000_000L)
                .endTime(1_700_000_060_000L)
                .summary(FinishRequest.Summary.builder()
                        .totalDistance(distance)
                        .build())
                .gpsPoints(List.of(
                        FinishRequest.GpsPoint.builder()
                                .seq(1)
                                .latitude(37.0)
                                .longitude(127.0)
                                .createdAt(1_700_000_000_000L)
                                .build(),
                        FinishRequest.GpsPoint.builder()
                                .seq(2)
                                .latitude(37.001)
                                .longitude(127.0)
                                .createdAt(1_700_000_001_000L)
                                .build()
                ))
                .cadenceRecords(List.of())
                .heartRateRecords(List.of())
                .rewards(rewards)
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

    private static final class Fixture {
        private final NamedParameterJdbcTemplate named;
        private final JdbcClient jdbc;

        private Fixture(DriverManagerDataSource dataSource) {
            named = new NamedParameterJdbcTemplate(dataSource);
            jdbc = JdbcClient.create(dataSource);
        }

        private RunService service(RunCompletionJobPort completion) {
            return new RunService(
                    new RunNativeRepository(named),
                    new ObjectMapper(),
                    completion
            );
        }

        private long insertUser(long exp, long credit) {
            return jdbc.sql("""
                    INSERT INTO users (email, total_exp, total_credit)
                    VALUES (:email, :exp, :credit)
                    RETURNING user_id
                    """)
                    .param("email", "reward-contract-" + UUID.randomUUID()
                            + "@example.invalid")
                    .param("exp", exp)
                    .param("credit", credit)
                    .query(Long.class)
                    .single();
        }

        private long insertSession(long userId) {
            return jdbc.sql("""
                    INSERT INTO run_session (user_id, type, device_type)
                    VALUES (:userId, 'ENTRY', 'PHONE')
                    RETURNING session_id
                    """)
                    .param("userId", userId)
                    .query(Long.class)
                    .single();
        }

        private String snapshot(long sessionId) {
            return jdbc.sql("""
                    SELECT jsonb_build_object(
                      'start_time', session.start_time,
                      'end_time', session.end_time,
                      'distance', session.total_distance,
                      'rewards', session.rewards_meta,
                      'exp', owner.total_exp,
                      'credit', owner.total_credit,
                      'gps', (SELECT count(*) FROM gps_points
                              WHERE session_id = session.session_id),
                      'route', (SELECT count(*) FROM run_route
                                WHERE session_id = session.session_id),
                      'job', (SELECT count(*) FROM ai_generation_job
                              WHERE session_id = session.session_id),
                      'report', (SELECT count(*) FROM run_ai_report
                                 WHERE session_id = session.session_id)
                    )::text
                    FROM run_session session
                    JOIN users owner ON owner.user_id = session.user_id
                    WHERE session.session_id = :sessionId
                    """)
                    .param("sessionId", sessionId)
                    .query(String.class)
                    .single();
        }

        private boolean booleanValue(String sql, long sessionId) {
            return jdbc.sql(sql)
                    .param("sessionId", sessionId)
                    .query(Boolean.class)
                    .single();
        }

        private long longValue(String sql, long sessionId) {
            return jdbc.sql(sql)
                    .param("sessionId", sessionId)
                    .query(Long.class)
                    .single();
        }

        private double doubleValue(String sql, long sessionId) {
            return jdbc.sql(sql)
                    .param("sessionId", sessionId)
                    .query(Double.class)
                    .single();
        }
    }
}
