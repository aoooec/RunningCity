-- C2. privacy_settings (user_id) 유니크 제약
-- findByUserId가 요청마다(친구 쇼룸은 친구 수만큼) 불리는데 user_id 인덱스가 없어 전체를 읽는다.
-- 사용자당 한 행이라는 전제(savePrivacySetting의 upsert)를 제약으로 옮긴다.
-- 로컬 측정용(2026-12-24). 적용 전 중복 0건 확인. 운영 DB에 적용한 적 없음.
ALTER TABLE privacy_settings
    ADD CONSTRAINT uk_privacy_settings_user UNIQUE (user_id);

ANALYZE privacy_settings;
