package com.runningcity.report.coaching.mission;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.Optional;

@Repository
@RequiredArgsConstructor
public class CoachingMissionRepository {
    private final JdbcClient jdbc;

    public Optional<ActiveCoachingMissionResponse> findActive(long ownerUserId) {
        return jdbc.sql("""
                SELECT mission_id, metric, operator, unit, target_metres,
                       status, activated_at
                FROM run_coaching_mission
                WHERE owner_user_id = :ownerUserId
                  AND status = 'ACTIVE'
                """)
                .param("ownerUserId", ownerUserId)
                .query((rs, row) -> new ActiveCoachingMissionResponse(
                        rs.getLong("mission_id"),
                        rs.getString("metric"),
                        rs.getString("operator"),
                        rs.getString("unit"),
                        rs.getLong("target_metres"),
                        rs.getString("status"),
                        rs.getObject("activated_at", OffsetDateTime.class)
                ))
                .optional();
    }
}
