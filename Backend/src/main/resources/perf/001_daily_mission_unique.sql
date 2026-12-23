-- C3. daily_mission (user_id, created_at) 유니크 제약
-- DailyMission 엔티티는 uk_daily_mission_user_date를 선언하지만 runningcity.sql에는 제약이 없다.
-- 로컬 측정용(2026-12-24). 운영 DB에 적용한 적 없음.

-- 1) 이미 생긴 중복 행 정리: 같은 (user_id, created_at)에서 mission_id가 가장 작은 행만 남긴다.
DELETE FROM daily_mission d
USING daily_mission k
WHERE d.user_id = k.user_id
  AND d.created_at = k.created_at
  AND d.mission_id > k.mission_id;

-- 2) 유니크 제약(유니크 인덱스가 함께 만들어진다)
ALTER TABLE daily_mission
    ADD CONSTRAINT uk_daily_mission_user_date UNIQUE (user_id, created_at);

ANALYZE daily_mission;
