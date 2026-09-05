package com.runningcity.report.coaching.result;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class CoachingResultSeenRepository {
    private final JdbcClient jdbc;

    public void insertOwned(long ownerUserId, long sessionId) {
        jdbc.sql("""
                INSERT INTO run_coaching_result_seen (
                    result_job_id, input_id, owner_user_id, session_id
                )
                SELECT result.job_id, result.input_id, job.user_id, job.session_id
                FROM run_coaching_generation_result result
                JOIN ai_generation_job job
                  ON job.job_id = result.job_id
                 AND job.input_id = result.input_id
                 AND job.job_type = 'RUN_COACHING_V1'
                 AND job.state = 'SUCCEEDED'
                JOIN ai_generation_input input
                  ON input.input_id = result.input_id
                 AND input.user_id = job.user_id
                 AND input.session_id = job.session_id
                 AND input.input_kind = 'RUN_COACHING_V1'
                JOIN run_session session
                  ON session.session_id = job.session_id
                 AND session.user_id = job.user_id
                 AND session.coaching_generation_lane = 'COACHING_V1'
                WHERE job.user_id = :ownerUserId
                  AND job.session_id = :sessionId
                ON CONFLICT DO NOTHING
                """)
                .param("ownerUserId", ownerUserId)
                .param("sessionId", sessionId)
                .update();
    }

    public Optional<CoachingResultSeenResponse> findOwned(long ownerUserId, long sessionId) {
        return jdbc.sql("""
                SELECT seen.session_id, seen.seen_at
                FROM run_coaching_result_seen seen
                JOIN run_coaching_generation_result result
                  ON result.job_id = seen.result_job_id
                 AND result.input_id = seen.input_id
                JOIN ai_generation_job job
                  ON job.job_id = result.job_id
                 AND job.input_id = result.input_id
                 AND job.user_id = seen.owner_user_id
                 AND job.session_id = seen.session_id
                 AND job.job_type = 'RUN_COACHING_V1'
                 AND job.state = 'SUCCEEDED'
                JOIN run_session session
                  ON session.session_id = job.session_id
                 AND session.user_id = job.user_id
                 AND session.coaching_generation_lane = 'COACHING_V1'
                WHERE seen.owner_user_id = :ownerUserId
                  AND seen.session_id = :sessionId
                """)
                .param("ownerUserId", ownerUserId)
                .param("sessionId", sessionId)
                .query((rs, row) -> new CoachingResultSeenResponse(
                        rs.getLong("session_id"),
                        true,
                        rs.getObject("seen_at", OffsetDateTime.class)
                ))
                .optional();
    }
}
