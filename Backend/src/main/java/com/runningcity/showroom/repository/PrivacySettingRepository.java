package com.runningcity.showroom.repository;


import com.runningcity.showroom.entity.PrivacySetting;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;


public interface PrivacySettingRepository extends JpaRepository<PrivacySetting, Long> {

    Optional<PrivacySetting> findByUserId(Long userId);

    java.util.List<PrivacySetting> findAllByUserIdIn(java.util.Collection<Long> userIds);

    /**
     * 사용자의 공개 설정 행이 없을 때만 기본값(모두 공개)으로 넣는다.
     * 동시에 들어온 다른 요청이 먼저 넣었으면 유니크 제약(uk_privacy_settings_user)에 걸려 아무것도 하지 않는다.
     */
    @Modifying
    @Query(value = "INSERT INTO privacy_settings (user_id) VALUES (:userId) ON CONFLICT (user_id) DO NOTHING",
            nativeQuery = true)
    int insertDefaultIfAbsent(@Param("userId") Long userId);

    /**
     * 설정 행을 잠그고 읽는다(SELECT ... FOR UPDATE). 같은 사용자의 저장 요청이 한 번에 하나씩 지나가게 하려고 쓴다.
     */
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from PrivacySetting p where p.userId = :userId")
    Optional<PrivacySetting> findByUserIdForUpdate(@Param("userId") Long userId);
}
