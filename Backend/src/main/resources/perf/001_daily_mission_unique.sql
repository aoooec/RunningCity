-- C3. daily_mission (user_id, created_at) 유니크 제약
-- DailyMission 엔티티는 uk_daily_mission_user_date를 선언하지만 runningcity.sql에는 제약이 없다.
-- 로컬 측정용(2026-12-24). 운영 DB에 적용한 적 없음.

-- 1) 이미 생긴 중복 행 정리: 같은 (user_id, created_at)에서 한 행만 남긴다.
--    보상을 받은 행 > 달성한 행 > 먼저 생긴 행 순으로 남길 행을 고른다.
--    (먼저 생긴 행만 남기면, 뒤에 생긴 행에서 보상을 받은 사용자가 한 번 더 받을 수 있게 된다.)
DELETE FROM daily_mission d
USING (
    SELECT mission_id,
           row_number() OVER (PARTITION BY user_id, created_at
                              ORDER BY claimed DESC, completed DESC, mission_id) AS rn
    FROM daily_mission
) ranked
WHERE d.mission_id = ranked.mission_id
  AND ranked.rn > 1;

-- 2) 유니크 제약(유니크 인덱스가 함께 만들어진다)
ALTER TABLE daily_mission
    ADD CONSTRAINT uk_daily_mission_user_date UNIQUE (user_id, created_at);

ANALYZE daily_mission;
