package com.runningcity.report.coaching.activation;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class CoachingSessionLaneRepository {
    private final JdbcClient jdbc;

    public Optional<GenerationLane> findOwnedFinalized(long ownerUserId, long sessionId) {
        return jdbc.sql("""
                SELECT CASE WHEN coaching_generation_lane = 'COACHING_V1'
                            THEN 'COACHING_V1' ELSE 'LEGACY' END AS generation_lane
                FROM run_session
                WHERE session_id = :sessionId
                  AND user_id = :ownerUserId
                  AND end_time IS NOT NULL
                """)
                .param("ownerUserId", ownerUserId)
                .param("sessionId", sessionId)
                .query(String.class)
                .optional()
                .map(GenerationLane::valueOf);
    }

    public boolean isCoaching(long sessionId) {
        return jdbc.sql("""
                SELECT EXISTS (
                    SELECT 1 FROM run_session
                    WHERE session_id = :sessionId
                      AND coaching_generation_lane = 'COACHING_V1'
                )
                """)
                .param("sessionId", sessionId)
                .query(Boolean.class)
                .single();
    }

    public enum GenerationLane {
        LEGACY,
        COACHING_V1
    }
}
