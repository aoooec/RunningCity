package com.runningcity.showroom.service;

import com.runningcity.boutique.entity.Boutique;
import com.runningcity.boutique.repository.BoutiqueRepository;
import com.runningcity.friendship.repository.FriendshipRepository;
import com.runningcity.report.repository.RunSessionRepository;
import com.runningcity.report.repository.RunSessionStats;
import com.runningcity.report.repository.RunSessionStatsRow;
import com.runningcity.run.entity.RunSession;
import com.runningcity.showroom.dto.*;
import com.runningcity.showroom.entity.UserCompleteSprite;
import com.runningcity.showroom.entity.UserEquippedItem;
import com.runningcity.showroom.entity.UserInventory;
import com.runningcity.showroom.mapper.UserEquippedItemMapper;
import com.runningcity.showroom.mapper.UserInventoryMapper;
import com.runningcity.showroom.repository.EquippedItemRepository;
import com.runningcity.showroom.repository.UserCompleteSpriteRepository;
import com.runningcity.showroom.repository.UserInventoryRepository;
import com.runningcity.user.entity.User;
import com.runningcity.user.repository.UserBriefView;
import com.runningcity.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZonedDateTime;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class ShowRoomService {

    private final UserInventoryRepository inventoryRepository;
    private final EquippedItemRepository equippedItemRepository;
    private final UserEquippedItemMapper userEquippedItemMapper;
    private final FriendshipRepository friendshipRepository;
    private final UserRepository userRepository;
    private final BoutiqueRepository boutiqueRepository;
    private final UserInventoryRepository userInventoryRepository;
    private final RunSessionRepository runSessionRepository;
    private final PrivacySettingService privacySettingService;
    private final UserCompleteSpriteRepository userCompleteSpriteRepository;

    /**
     * 인벤토리에 신규 아이템 추가
     * (상점 구매 전용 - 중복 구매는 이미 Controller/Service에서 검증됨)
     *
     * @param userId 유저 ID
     * @param itemId 아이템 ID
     * @return 생성된 인벤토리 ID
     */
    @Transactional(propagation = Propagation.MANDATORY) //부모 트랜젝션이 존재하고 그 하위에서 굴러가는 트랜젝션에 붙이는 메서드
    public Long addItem(Long userId, Long itemId) {
        // 신규 아이템 생성 (quantity = 1 고정)
        UserInventory newInventory = UserInventory.create(userId, itemId);
        UserInventory saved = inventoryRepository.save(newInventory);
        return saved.getInventoryId();
    }

    // ============================================
    // 2️⃣ 가챠 전용 메서드
    // ============================================

    /**
     * 가챠 획득 - 신규 추가 또는 수량 증가
     *
     * 특징:
     * - 중복 획득 가능
     * - 중복 시 quantity += 1
     * - 같은 아이템 여러 번 뽑을 수 있음
     *
     * @param userId 사용자 ID
     * @param itemId 아이템 ID
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public void addItemFromGacha(Long userId, Long itemId) {
        // 이미 보유한 아이템인지 확인
        Optional<UserInventory> existing = inventoryRepository
                .findByUserIdAndItemId(userId, itemId);

        if (existing.isPresent()) {
            // 중복 획득 → 수량 +1
            UserInventory inventory = existing.get();
            inventory.increaseQuantity(1);

            log.info("🎰 [가챠 중복] userId={}, itemId={}, 수량: {} → {}",
                    userId, itemId, inventory.getQuantity() - 1, inventory.getQuantity());
        } else {
            // 첫 획득 → 신규 추가
            UserInventory newInventory = UserInventory.create(userId, itemId);
            inventoryRepository.save(newInventory);

            log.info("🎰 [가챠 신규] userId={}, itemId={}", userId, itemId);
        }
    }

    /**
     * 유저가 특정 아이템을 보유하고 있는지 확인
     * 
     * @param userId 유저 ID
     * @param itemId 아이템 ID
     * @return 보유 여부
     */
    @Transactional(readOnly = true)
    public boolean hasItem(Long userId, Long itemId) {
        return inventoryRepository.existsByUserIdAndItemId(userId, itemId);
    }


    /**
     * 유저가 현재 착용한 아이템 리스트 조회
     *
     * @param userId 유저 ID
     * @return 유저가 현재 착용한 아이템 리스트
     */
//    public List<UserEquippedItemResponse> getUserEquippedItemList(Long userId) {
//
////        return equippedItemRepository.findByUserId(userId)
////                .stream()
////                .map(UserEquippedItemResponse::fromEntity)
////                .collect(Collectors.toList());
//        return equippedItemRepository.findEquippedItemsByUserId(userId);
//    }


    /**
     * 유저가 갖고있는 아이템 리스트 조회
     *
     * @param userId 유저 ID
     * @return 유저가 갖고있는 아이템 리스트
     */
    public List<UserInventoryResponse> getUserInventory(Long userId) {

        List<Object[]> rows = inventoryRepository.findInventoryJoinItem(userId);

        return rows.stream()
                .map(row -> {
                    UserInventory ui = (UserInventory) row[0];
                    Boutique b = (Boutique) row[1];
                    return UserInventoryMapper.toDto(ui, b);
                })
                .toList();
    }
//    public List<UserInventoryResponse> getUserInventoryList(Long userId) {
//
//        return inventoryRepository.findByUserId(userId)
//                .stream()
//                .map(UserInventoryResponse::fromEntity)
//                .collect(Collectors.toList());
//    }

    @Transactional
    public void changeClothes(Long userId, List<UserEquippedItemRequest> reqList){
        this.deleteEquippedItemAllByUserId(userId);
        this.addEquippedItem(userId, reqList);
    }

    // 유저 착장 리스트 저장
    @Transactional(propagation = Propagation.MANDATORY)
    public void addEquippedItem(Long userId, List<UserEquippedItemRequest> reqList) {
        for (UserEquippedItemRequest req : reqList) {
            if (req.getItemId()!= null && req.getItemId() != 0) {
                UserEquippedItem equippedItem = userEquippedItemMapper.toEntity(userId, req);
                log.info(equippedItem.toString());
                equippedItemRepository.save(equippedItem);
            }
        }
    }

    // 유저 착장 리스트 전체 삭제
    @Transactional(propagation = Propagation.MANDATORY)
    public void deleteEquippedItemAllByUserId(Long userId) {
        equippedItemRepository.deleteAllByUserId(userId);
    }

    public MyOfficeResponse getMyOffice(Long userId) {
        // 운동 통계 계산 (기존 로직 그대로)
        RunSessionStats stats = runSessionRepository.aggregateFinishedByUserId(userId);
        double totalDist = stats.totalDist();
        double maxDist = stats.maxDist();
        double avgPace = stats.avgPace();
        double bestPace = stats.bestPace();
        long totalEntryCnt = stats.totalEntryCnt();

        // 현재 사용자 착장 아이템 리스트 (기존)
        List<UserEquippedItemResponse> userEquippedItemList = this.getUserEquippedItemList(userId);

        // 🆕 Privacy 설정 조회 추가
        PrivacySettingResponse privacySetting = privacySettingService.getPrivacySetting(userId);

        // 🔄 Privacy 포함해서 반환
        return MyOfficeResponse.create(
                totalDist,
                maxDist,
                avgPace,
                bestPace,
                totalEntryCnt,
                userEquippedItemList,
                privacySetting  // 🆕 추가
        );
    }


    /**
     * 📦 모든 아이템 정보 조회 (캐싱!)
     *
     * 캐시 동작:
     * - 최초 1회만 DB 조회
     * - 이후 Redis에서 조회
     * - 서버 재시작 전까지 유지
     *
     * @return itemId를 키로 하는 아이템 맵
     */
    @Cacheable(value = "allItems")
    public Map<Long, Boutique> getAllItemsMap() {
        log.info("🔍 [캐시 미스] 아이템 정보 DB 조회 시작");

        List<Boutique> allItems = boutiqueRepository.findAll();

        Map<Long, Boutique> result = allItems.stream()
                .collect(Collectors.toMap(Boutique::getItemId, item -> item));

        log.info("✅ [캐시 저장] 아이템 {}개 로드 완료", result.size());
        return result;
    }

// =========================================
// 🔧 완성 스프라이트 지원 추가
// =========================================


    /**
     * 유저의 장착 아이템 목록 조회 (완성 스프라이트 우선)
     *
     * @param userId 유저 ID
     * @return 장착 아이템 응답 DTO 목록
     */
    @Transactional(readOnly = true)
    public List<UserEquippedItemResponse> getUserEquippedItemList(Long userId) {
        log.debug("🎨 아이템 목록 조회 - userId: {}", userId);

        // ⭐ Step 1: 완성 스프라이트 확인
        Optional<UserCompleteSprite> completeSprite =
                userCompleteSpriteRepository.findByUserId(userId);

        if (completeSprite.isPresent()) {
            // ✅ 완성 스프라이트 사용
            log.debug("✨ 완성 스프라이트 사용 - userId: {}, path: {}",
                    userId, completeSprite.get().getSpritePath());

            return List.of(
                    UserEquippedItemResponse.forCompleteSprite(
                            completeSprite.get().getSpritePath()
                    )
            );
        }

        // ✅ 개별 파츠 조합 (기존 로직)
        log.debug("🧩 개별 파츠 조합 - userId: {}", userId);
        return equippedItemRepository.findEquippedItemsByUserId(userId);
    }
    // ========================================
    // 🆕 단일 유저 아바타 정보 조회 (통계 + Privacy)
    // ========================================

    /**
     * 단일 유저의 아바타 정보 조회 (공통 메서드)
     *
     * - getMyOffice의 통계 계산 로직 재사용
     * - PrivacySetting 정보 추가
     * - ⭐ 완성 스프라이트 지원
     *
     * @param userId 조회할 유저 ID
     * @return 아바타 정보 (통계 + 장착 아이템 + Privacy)
     */
    @Transactional(readOnly = true)
    public RandomAvatarResponse getUserAvatarWithStats(Long userId) {
        log.debug("🎨 단일 유저 아바타 조회 - userId: {}", userId);

        // Step 1: 유저 정보 조회
        User user = userRepository.findById(userId).orElse(null);
        if (user == null) {
            log.warn("⚠️ 유저를 찾을 수 없음 - userId: {}", userId);
            return null;
        }

        // Step 2: 운동 통계 계산 (getMyOffice 로직 재사용!)
        RunSessionStats stats = runSessionRepository.aggregateFinishedByUserId(userId);
        double totalDist = stats.totalDist();
        double maxDist = stats.maxDist();
        double avgPace = stats.avgPace();
        double bestPace = stats.bestPace();
        long totalEntryCnt = stats.totalEntryCnt();

        // Step 3: 장착 아이템 조회 (⭐ 완성 스프라이트 자동 처리!)
        List<UserEquippedItemResponse> equippedItems = getUserEquippedItemList(userId);

        // UserEquippedItemResponse → EquippedItemDto 변환
        List<RandomAvatarResponse.EquippedItemDto> equippedItemDtos =
                equippedItems.stream()
                        .map(item -> RandomAvatarResponse.EquippedItemDto.builder()
                                .itemId(item.getItemId())
                                .category(item.getCategory())
                                .subcategory(item.getSubcategory())
                                .style(item.getStyle())
                                .basePath(item.getBasePath())
                                .spriteType(item.getSpriteType())  // ⭐ 추가!
                                .build())
                        .toList();

        // Step 4: Privacy 설정 조회
        PrivacySettingResponse privacySetting = privacySettingService.getPrivacySetting(userId);

        // Step 5: 응답 DTO 생성
        return RandomAvatarResponse.builder()
                .userId(user.getUserId())
                .nickname(user.getNickname())
                .level(user.getLevel())
                .equippedItems(equippedItemDtos)
                // 통계 정보
                .totalDist(totalDist)
                .maxDist(maxDist)
                .avgPace(avgPace)
                .bestPace(bestPace)
                .totalEntryCnt(totalEntryCnt)
                // Privacy 정보
                .privacySetting(privacySetting)
                .build();
    }

    // ========================================
    // 👥 친구 쇼룸 조회 (리팩토링)
    // ========================================

    @Transactional(readOnly = true)
    public List<RandomAvatarResponse> getFriendAvatars(Long currentUserId, Integer size) {
        log.info("👥 [시작] 친구 아바타 조회 - userId: {}, size: {}", currentUserId, size);

        // Step 1: 친구 목록 조회
        List<Long> friendUserIds = friendshipRepository.findAllRelatedUserIds(currentUserId);

        if (friendUserIds.isEmpty()) {
            log.warn("⚠️ 친구가 없습니다. - userId: {}", currentUserId);
            return List.of();
        }

        // Step 2: 친구 조회 (레벨 높은 순, 필요한 컬럼만)
        List<UserBriefView> friends;
        if (size != null && size > 0) {
            int validSize = Math.min(size, 50);
            friends = userRepository.findBriefByUserIdInOrderByLevelDesc(
                    friendUserIds,
                    PageRequest.of(0, validSize)
            );
        } else {
            friends = userRepository.findBriefByUserIdInOrderByLevelDesc(friendUserIds);
        }

        if (friends.isEmpty()) {
            log.error("⚠️ [데이터 정합성 오류] 친구 ID는 있지만 User 데이터가 없음");
            return List.of();
        }

        // Step 3: 친구들의 아바타 정보를 테이블마다 한 번씩 묶어서 조회
        List<RandomAvatarResponse> result = buildAvatars(friends);

        log.info("✅ [완료] 친구 아바타 조회 성공 - 반환: {}명", result.size());
        return result;
    }

    /**
     * 여러 사용자의 아바타 정보(통계 + 착장 + Privacy)를 묶어서 만든다.
     * getUserAvatarWithStats를 사용자마다 부르면 사용자 수 × 5종의 SQL이 나간다.
     * 여기서는 통계·완성 스프라이트·착장·태그·공개 설정을 각각 IN 조회 한 번으로 읽는다.
     * 결과 순서는 입력 순서와 같고, 사용자별 값은 getUserAvatarWithStats와 같다.
     */
    private List<RandomAvatarResponse> buildAvatars(List<UserBriefView> users) {
        if (users.isEmpty()) {
            return List.of();
        }
        List<Long> userIds = users.stream().map(UserBriefView::getUserId).toList();

        // 통계: 종료 세션이 없는 사용자는 줄이 없다
        Map<Long, RunSessionStats> statsByUser = new HashMap<>();
        for (RunSessionStatsRow row : runSessionRepository.aggregateFinishedByUserIdIn(userIds)) {
            statsByUser.put(row.userId(), row.toStats());
        }
        RunSessionStats emptyStats = new RunSessionStats(null, null, null, null, 0L, null);

        // 완성 스프라이트가 있으면 그것만 쓴다 (getUserEquippedItemList와 같은 우선순위)
        Map<Long, UserCompleteSprite> spriteByUser = new HashMap<>();
        for (UserCompleteSprite sprite : userCompleteSpriteRepository.findAllByUserIdIn(userIds)) {
            spriteByUser.put(sprite.getUserId(), sprite);
        }

        // 개별 파츠: 완성 스프라이트가 없는 사용자만
        List<Long> compositeUserIds = userIds.stream()
                .filter(id -> !spriteByUser.containsKey(id))
                .toList();
        Map<Long, List<UserEquippedItemResponse>> itemsByUser = new HashMap<>();
        if (!compositeUserIds.isEmpty()) {
            for (UserEquippedItemRow row : equippedItemRepository.findEquippedItemRowsByUserIdIn(compositeUserIds)) {
                itemsByUser.computeIfAbsent(row.userId(), k -> new ArrayList<>()).add(row.toResponse());
            }
        }

        Map<Long, PrivacySettingResponse> privacyByUser = privacySettingService.getPrivacySettings(userIds);

        List<RandomAvatarResponse> result = new ArrayList<>(users.size());
        for (UserBriefView user : users) {
            Long userId = user.getUserId();
            RunSessionStats stats = statsByUser.getOrDefault(userId, emptyStats);

            UserCompleteSprite sprite = spriteByUser.get(userId);
            List<UserEquippedItemResponse> equippedItems = sprite != null
                    ? List.of(UserEquippedItemResponse.forCompleteSprite(sprite.getSpritePath()))
                    : itemsByUser.getOrDefault(userId, List.of());

            List<RandomAvatarResponse.EquippedItemDto> equippedItemDtos = equippedItems.stream()
                    .map(item -> RandomAvatarResponse.EquippedItemDto.builder()
                            .itemId(item.getItemId())
                            .category(item.getCategory())
                            .subcategory(item.getSubcategory())
                            .style(item.getStyle())
                            .basePath(item.getBasePath())
                            .spriteType(item.getSpriteType())
                            .build())
                    .toList();

            result.add(RandomAvatarResponse.builder()
                    .userId(userId)
                    .nickname(user.getNickname())
                    .level(user.getLevel())
                    .equippedItems(equippedItemDtos)
                    .totalDist(stats.totalDist())
                    .maxDist(stats.maxDist())
                    .avgPace(stats.avgPace())
                    .bestPace(stats.bestPace())
                    .totalEntryCnt(stats.totalEntryCnt())
                    .privacySetting(privacyByUser.get(userId))
                    .build());
        }
        return result;
    }

    // ========================================
    // 🎲 글로벌 쇼룸 조회 (리팩토링)
    // ========================================

    @Transactional(readOnly = true)
    public List<RandomAvatarResponse> getRandomAvatars(Long currentUserId, int size) {
        log.info("🎲 [시작] 랜덤 아바타 조회 - userId: {}, size: {}", currentUserId, size);

        // Step 1: 친구 목록 조회
        List<Long> friendUserIds = friendshipRepository.findAllRelatedUserIds(currentUserId);

        // Step 2: 제외할 유저 목록
        List<Long> excludedUserIds = new ArrayList<>(friendUserIds);
        excludedUserIds.add(currentUserId);

        // Step 3: 랜덤 유저 조회
        int fetchSize = (int) (size * 1.5);
        List<UserBriefView> randomUsers = userRepository.findRandomUserBriefsWithEquippedItems(
                excludedUserIds,
                fetchSize
        );

        if (randomUsers.isEmpty()) {
            log.warn("⚠️ 조회 가능한 유저가 없습니다.");
            return List.of();
        }

        // Step 4: 앞에서부터 size명만 골라 아바타 정보를 묶어서 조회
        // (기존에도 limit(size)까지만 조회했다)
        List<RandomAvatarResponse> result = buildAvatars(
                randomUsers.stream().limit(Math.max(size, 0)).toList()
        );

        log.info("✅ [완료] 랜덤 아바타 조회 성공 - 반환: {}명", result.size());
        return result;
    }

    /**
     * 🎁 신규 유저에게 기본 아바타 지급
     *
     * @param userId 신규 유저 ID
     */
    @Transactional
    public void giveDefaultAvatar(Long userId) {
        log.info("🎁 기본 아바타 지급 시작: userId={}", userId);

        // 기본 지급 아이템 ID 목록
        List<Long> defaultItemIds = List.of(1L, 179L, 251L, 287L, 276L, 706L, 703L);

        try {
            // 1️⃣ 아이템 정보 조회
            List<Boutique> defaultItems = boutiqueRepository.findAllById(defaultItemIds);

            if (defaultItems.isEmpty()) {
                log.error("❌ 기본 아이템 조회 실패: userId={}", userId);
                return;
            }

            if (defaultItems.size() != defaultItemIds.size()) {
                log.warn("⚠️ 일부 기본 아이템 없음: 조회됨={}, 기대={}",
                        defaultItems.size(), defaultItemIds.size());
            }

            // 2️⃣ 인벤토리에 추가 (정적 팩터리 메서드 사용)
            List<UserInventory> inventoryItems = defaultItems.stream()
                    .map(item -> UserInventory.create(userId, item.getItemId()))
                    .toList();

            userInventoryRepository.saveAll(inventoryItems);
            log.info("📦 인벤토리 추가 완료: userId={}, 개수={}", userId, inventoryItems.size());

            // 3️⃣ 자동 장착 (정적 팩터리 메서드 사용)
            ZonedDateTime now = ZonedDateTime.now();
            List<UserEquippedItem> equippedItems = defaultItems.stream()
                    .map(item -> UserEquippedItem.create(
                            userId,
                            item.getItemId(),
                            item.getCategory(),      // Enum 타입
                            item.getSubcategory(),   // Enum 타입
                            item.getStyle(),         // Enum 타입
                            now
                    ))
                    .toList();

            equippedItemRepository.saveAll(equippedItems);
            log.info("👕 자동 장착 완료: userId={}, 개수={}", userId, equippedItems.size());

            log.info("✅ 기본 아바타 지급 완료: userId={}, 아이템={}개", userId, defaultItems.size());

        } catch (Exception e) {
            log.error("❌ 기본 아바타 지급 중 에러 발생: userId={}", userId, e);
            // 예외를 다시 던지지 않음 (회원가입은 성공으로 처리)
        }
    }
}