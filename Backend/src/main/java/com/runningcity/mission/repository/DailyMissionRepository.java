package com.runningcity.mission.repository;

import com.runningcity.mission.entity.DailyMission;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.ZonedDateTime;
import java.util.Optional;

public interface DailyMissionRepository extends JpaRepository<DailyMission, Long> {

    Optional<DailyMission> findByUserIdAndDate(Long userId, ZonedDateTime date);
    // 기존 DailyMissionRepository에 아래 메서드 추가
    int countByUserIdAndDateGreaterThanEqualAndDateLessThanAndCompletedTrue(
            Long userId, ZonedDateTime startInclusive, ZonedDateTime endExclusive);

    /**
     * 같은 사용자·같은 날짜의 미션이 없을 때만 넣는다.
     * 동시에 들어온 다른 요청이 먼저 넣었으면 유니크 제약(uk_daily_mission_user_date)에 걸려 아무것도 하지 않는다(0 반환).
     * 예외가 나지 않으므로 같은 트랜잭션에서 이어서 조회할 수 있다.
     */
    @Modifying
    @Query(value = """
            INSERT INTO daily_mission (user_id, created_at, target_km, current_km, completed, claimed, updated_at)
            VALUES (:userId, :date, :targetKm, 0, false, false, now())
            ON CONFLICT (user_id, created_at) DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(@Param("userId") Long userId,
                       @Param("date") ZonedDateTime date,
                       @Param("targetKm") double targetKm);

    /**
     * 아직 받지 않은 미션만 "받음"으로 바꾼다. 바꾼 행 수를 돌려준다(1이면 이 요청이 수령한 것, 0이면 이미 받은 것).
     * 확인과 변경을 한 문장으로 해서, 수령 요청이 동시에 와도 한 건만 1을 받는다.
     */
    @Modifying
    @Query(value = "UPDATE daily_mission SET claimed = true, updated_at = now() WHERE mission_id = :missionId AND claimed = false",
            nativeQuery = true)
    int markClaimedIfUnclaimed(@Param("missionId") Long missionId);

}
