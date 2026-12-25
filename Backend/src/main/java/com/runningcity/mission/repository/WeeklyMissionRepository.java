// src/main/java/com/runningcity/mission/repository/WeeklyMissionRepository.java
package com.runningcity.mission.repository;

import com.runningcity.mission.entity.WeeklyMission;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.ZonedDateTime;
import java.util.Optional;

public interface WeeklyMissionRepository extends JpaRepository<WeeklyMission, Long> {
    Optional<WeeklyMission> findByUserIdAndWeekStart(Long userId, ZonedDateTime weekStart);

    /**
     * 같은 사용자·같은 주의 미션이 없을 때만 넣는다. 동시에 온 다른 요청이 먼저 넣었으면
     * 유니크 제약(uk_weekly_mission_user_week)에 걸려 아무것도 하지 않는다. 예외가 나지 않아 이어서 조회할 수 있다.
     */
    @Modifying
    @Query(value = """
            INSERT INTO weekly_mission (user_id, week_start, target_days)
            VALUES (:userId, :weekStart, :targetDays)
            ON CONFLICT (user_id, week_start) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("userId") Long userId,
                       @Param("weekStart") ZonedDateTime weekStart,
                       @Param("targetDays") int targetDays);

    /** 아직 받지 않은 주간 미션만 "받음"으로 바꾼다. 1이면 이 요청이 수령한 것, 0이면 이미 받은 것. */
    @Modifying
    @Query(value = "UPDATE weekly_mission SET claimed = true, updated_at = now() WHERE weekly_mission_id = :missionId AND claimed = false",
            nativeQuery = true)
    int markClaimedIfUnclaimed(@Param("missionId") Long missionId);
}
