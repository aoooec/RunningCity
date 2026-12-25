package com.runningcity.showroom.service;

import com.runningcity.showroom.dto.PrivacySettingRequest;
import com.runningcity.showroom.dto.PrivacySettingResponse;
import com.runningcity.showroom.entity.PrivacySetting;
import com.runningcity.showroom.entity.UserTag;
import com.runningcity.showroom.mapper.PrivacySettingMapper;
import com.runningcity.showroom.repository.PrivacySettingRepository;
import com.runningcity.showroom.repository.UserTagRepository;
import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class PrivacySettingService {

    private final PrivacySettingRepository settingRepo;
    private final UserTagRepository tagRepo;
    private final PrivacySettingMapper mapper;

    @Transactional
    public void savePrivacySetting(Long userId, PrivacySettingRequest req) {

        // PrivacySetting upsert
        // 행이 없으면 먼저 만들고 다시 읽는다. "조회 후 없으면 생성"은 첫 저장이 동시에 오면
        // 둘 다 생성으로 가서 한쪽이 유니크 제약 위반으로 실패한다.
        settingRepo.insertDefaultIfAbsent(userId);
        // 설정 행을 잠근 채로 태그를 교체한다. 태그 교체는 "전부 지우고 다시 넣기"라서,
        // 같은 사용자의 저장이 겹치면 둘 다 지운 뒤 같은 태그를 넣다가 한쪽이 유니크 제약(uk_user_tag) 위반으로 실패한다.
        PrivacySetting setting = settingRepo.findByUserIdForUpdate(userId)
                .orElseThrow(() -> new IllegalStateException("privacy_settings row missing after insertDefaultIfAbsent"));

        mapper.updateEntity(setting, req);
        settingRepo.save(setting);

        // 요청에 태그 목록이 없으면 태그는 건드리지 않는다. 빈 목록([])이면 모두 지운다.
        if (req.getTags() == null) {
            return;
        }

        // Tags 업데이트
        tagRepo.deleteAllByUserId(userId);

        // 한 요청에 같은 태그가 두 번 들어 있으면 한 번만 넣는다(순서는 처음 나온 순).
        new LinkedHashSet<>(req.getTags()).forEach(tag -> {
            UserTag userTag = UserTag.create(userId, tag);
            tagRepo.save(userTag);
        });
    }

    // 내 사무실 설정 조회(데이터 없어도 무조건 response dto 리턴됨 -> 없을 경우 default response dto 생성해서 리턴)
    public PrivacySettingResponse getPrivacySetting(Long userId) {
        // 태그 조회
        List<UserTag> tags = tagRepo.findAllByUserId(userId);

        return settingRepo.findByUserId(userId)
                .map(setting -> PrivacySettingResponse.fromEntity(setting, tags))
                .orElseGet(() -> PrivacySettingResponse.createDefault(userId, tags));
    }

    /**
     * getPrivacySetting의 여러 사용자 판. 설정과 태그를 각각 한 번에 읽는다.
     * 설정이 없는 사용자는 getPrivacySetting과 같이 기본값을 돌려준다.
     */
    public java.util.Map<Long, PrivacySettingResponse> getPrivacySettings(List<Long> userIds) {
        java.util.Map<Long, List<UserTag>> tagsByUser = new java.util.HashMap<>();
        for (UserTag tag : tagRepo.findAllByUserIdInOrderByIdAsc(userIds)) {
            tagsByUser.computeIfAbsent(tag.getUserId(), k -> new java.util.ArrayList<>()).add(tag);
        }
        java.util.Map<Long, PrivacySetting> settingByUser = new java.util.HashMap<>();
        for (PrivacySetting setting : settingRepo.findAllByUserIdIn(userIds)) {
            settingByUser.put(setting.getUserId(), setting);
        }
        java.util.Map<Long, PrivacySettingResponse> result = new java.util.HashMap<>();
        for (Long userId : userIds) {
            List<UserTag> tags = tagsByUser.getOrDefault(userId, List.of());
            PrivacySetting setting = settingByUser.get(userId);
            result.put(userId, setting != null
                    ? PrivacySettingResponse.fromEntity(setting, tags)
                    : PrivacySettingResponse.createDefault(userId, tags));
        }
        return result;
    }
}
