package com.runningcity.report.coaching.status;

import com.runningcity.report.job.domain.AiJobState;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Optional;

@Repository
public class CoachingStatusRepository {
    static final String OWNED_STATUS_SQL = """
            SELECT job.state,
                   CASE WHEN job.state = 'FAILED_RETRYABLE'
                              AND job.attempt_count < job.max_attempts
                        THEN job.next_attempt_at
                        ELSE NULL
                   END AS retry_available_at,
                   job.state = 'FAILED_RETRYABLE'
                       AND job.attempt_count < job.max_attempts
                       AND job.next_attempt_at IS NOT NULL
                       AND job.next_attempt_at <= clock_timestamp() AS retry_allowed
            FROM ai_generation_job job
            JOIN run_session session
              ON session.session_id = job.session_id
             AND session.user_id = job.user_id
            JOIN ai_generation_input input
              ON input.input_id = job.input_id
             AND input.user_id = job.user_id
             AND input.session_id = job.session_id
             AND input.input_kind = 'RUN_COACHING_V1'
            WHERE job.session_id = :sessionId
              AND job.user_id = :ownerUserId
              AND session.user_id = :ownerUserId
              AND session.coaching_generation_lane = 'COACHING_V1'
              AND job.job_type = 'RUN_COACHING_V1'
            """;

    static final String RETRY_SQL = """
            UPDATE ai_generation_job job
               SET state = 'PENDING',
                   next_attempt_at = NULL,
                   updated_at = clock_timestamp()
              FROM run_session session, ai_generation_input input
             WHERE job.session_id = :sessionId
               AND job.user_id = :ownerUserId
               AND job.job_type = 'RUN_COACHING_V1'
               AND job.state = 'FAILED_RETRYABLE'
               AND job.attempt_count < job.max_attempts
               AND job.next_attempt_at IS NOT NULL
               AND job.next_attempt_at <= clock_timestamp()
               AND session.session_id = job.session_id
               AND session.user_id = job.user_id
               AND session.user_id = :ownerUserId
               AND session.coaching_generation_lane = 'COACHING_V1'
               AND input.input_id = job.input_id
               AND input.user_id = job.user_id
               AND input.session_id = job.session_id
               AND input.input_kind = 'RUN_COACHING_V1'
            """;

    private final JdbcClient jdbcClient;

    public CoachingStatusRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    public Optional<CoachingStatusResponse> findOwned(long ownerUserId, long sessionId) {
        return jdbcClient.sql(OWNED_STATUS_SQL)
                .param("ownerUserId", ownerUserId)
                .param("sessionId", sessionId)
                .query((result, rowNumber) -> {
                    AiJobState state = AiJobState.valueOf(result.getString("state"));
                    OffsetDateTime retryAvailableAt = result.getObject(
                            "retry_available_at", OffsetDateTime.class
                    );
                    return new CoachingStatusResponse(
                            state,
                            result.getBoolean("retry_allowed"),
                            retryAvailableAt
                    );
                })
                .optional();
    }

    public int retryOwnedDue(long ownerUserId, long sessionId) {
        return jdbcClient.sql(RETRY_SQL)
                .param("ownerUserId", ownerUserId)
                .param("sessionId", sessionId)
                .update();
    }

}
