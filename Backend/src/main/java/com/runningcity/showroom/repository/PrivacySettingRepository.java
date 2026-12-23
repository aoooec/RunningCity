package com.runningcity.showroom.repository;


import com.runningcity.showroom.entity.PrivacySetting;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;


public interface PrivacySettingRepository extends JpaRepository<PrivacySetting, Long> {

    Optional<PrivacySetting> findByUserId(Long userId);

    java.util.List<PrivacySetting> findAllByUserIdIn(java.util.Collection<Long> userIds);
}
