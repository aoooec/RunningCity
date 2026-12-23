package com.runningcity.showroom;

import com.runningcity.showroom.dto.MyOfficeResponse;
import com.runningcity.showroom.dto.RandomAvatarResponse;
import com.runningcity.showroom.dto.UserEquippedItemResponse;
import com.runningcity.showroom.mapper.PrivacySettingMapper;
import com.runningcity.showroom.mapper.UserEquippedItemMapper;
import com.runningcity.showroom.service.PrivacySettingService;
import com.runningcity.showroom.service.ShowRoomService;
import com.runningcity.support.PostgresIntegrationTest;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * 친구 쇼룸은 친구마다 5~6종의 SQL을 따로 보내던 것을 테이블마다 한 번씩 묶어 조회하게 바꿨다.
 * (1) 묶어서 만든 아바타가 사용자 한 명을 조회하는 경로(getMyOffice)와 같은 값을 내는지,
 * (2) 친구 수가 늘어도 SQL 수가 늘지 않는지 확인한다.
 */
@Import({ShowRoomService.class, PrivacySettingService.class, PrivacySettingMapper.class, UserEquippedItemMapper.class})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ShowRoomAvatarBatchTest extends PostgresIntegrationTest {

    @Autowired
    ShowRoomService showRoomService;
    @Autowired
    PrivacySettingService privacySettingService;
    @Autowired
    EntityManagerFactory entityManagerFactory;

    long owner;
    /** 레벨이 높은 순으로 만든 친구들. 기대하는 응답 순서와 같다. */
    final List<Long> friends = new ArrayList<>();
    long friendWithSprite;
    long friendWithoutSessions;
    long friendWithoutPrivacy;
    long friendWithTags;

    @BeforeAll
    void setUp() {
        long hair = newItem("hair", "buzzcut", null, "black", "test_hair", "test/hair/buzzcut");
        long eyes = newItem("head", "eyes", "neutral", null, "test_eyes", "test/head/eyes/neutral");
        long body = newItem("bodies", "male", null, "light", "test_body", "test/bodies/male");

        owner = newUser(1);
        for (int i = 0; i < 8; i++) {
            long friend = newUser(50 - i); // 레벨 50, 49, ... 순
            friends.add(friend);
            befriend(owner, friend);
            equip(friend, body, "bodies", "male", null);
            equip(friend, hair, "hair", "buzzcut", null);
            equip(friend, eyes, "head", "eyes", "neutral");
            jdbc.update("INSERT INTO privacy_settings (user_id, is_global_public, show_avg_pace) VALUES (?, ?, ?)",
                    friend, i % 2 == 0, i % 3 == 0);
            newSession(friend, "NORMAL", 1000.25 + i * 311.5, 300 + i, true);
            newSession(friend, i % 2 == 0 ? "ENTRY" : "NORMAL", 5000.125 + i * 97.75, 280 + i, true);
            newSession(friend, "NORMAL", 42195.0, 250, false); // 진행 중: 통계에서 빠져야 한다
        }
        friendWithTags = friends.get(0);
        jdbc.update("INSERT INTO user_tags (user_id, tag_name) VALUES (?, 'zeta'), (?, 'alpha')", friendWithTags, friendWithTags);

        friendWithSprite = friends.get(1);
        jdbc.update("INSERT INTO user_complete_sprites (user_id, sprite_name, sprite_path) VALUES (?, 'done', '/sprites/done.png')",
                friendWithSprite);

        friendWithoutSessions = friends.get(2);
        jdbc.update("DELETE FROM run_session WHERE user_id = ?", friendWithoutSessions);

        friendWithoutPrivacy = friends.get(3);
        jdbc.update("DELETE FROM privacy_settings WHERE user_id = ?", friendWithoutPrivacy);
    }

    private long newItem(String category, String subcategory, String style, String color, String assetKey, String basePath) {
        return jdbc.queryForObject("""
                INSERT INTO boutique_items (category, subcategory, style, color, name, asset_key, base_path,
                                            rarity, price_cr, obtain_method)
                VALUES (?, ?, ?, ?, ?, ?, ?, 'common', 0, 'store')
                RETURNING item_id
                """, Long.class, category, subcategory, style, color, assetKey, assetKey, basePath);
    }

    private void equip(long userId, long itemId, String category, String subcategory, String style) {
        jdbc.update("INSERT INTO user_equipped_items (user_id, item_id, category, subcategory, style) VALUES (?, ?, ?, ?, ?)",
                userId, itemId, category, subcategory, style);
    }

    private void befriend(long a, long b) {
        jdbc.update("INSERT INTO friendship (requester_id, addressee_id, status, created_at, updated_at) VALUES (?, ?, 'ACCEPTED', now(), now())",
                a, b);
    }

    @Test
    @DisplayName("친구는 레벨 높은 순으로, size만큼만 나온다")
    void friendsAreOrderedByLevelAndLimitedBySize() {
        List<RandomAvatarResponse> all = showRoomService.getFriendAvatars(owner, 50);
        List<RandomAvatarResponse> three = showRoomService.getFriendAvatars(owner, 3);

        assertThat(all).extracting(RandomAvatarResponse::getUserId).containsExactlyElementsOf(friends);
        assertThat(three).extracting(RandomAvatarResponse::getUserId).containsExactlyElementsOf(friends.subList(0, 3));
    }

    @Test
    @DisplayName("묶어서 만든 아바타의 통계·착장·공개 설정이 사용자 한 명을 조회한 결과와 같다")
    void batchAvatarsMatchSingleUserPath() {
        List<RandomAvatarResponse> avatars = showRoomService.getFriendAvatars(owner, 50);

        assertThat(avatars).hasSize(friends.size());
        for (RandomAvatarResponse avatar : avatars) {
            MyOfficeResponse single = showRoomService.getMyOffice(avatar.getUserId());

            // 합계는 더하는 순서에 따라 마지막 자릿수가 달라질 수 있어 상대오차로 비교한다.
            assertThat(avatar.getTotalDist())
                    .isCloseTo(single.getTotalDist(), within(Math.abs(single.getTotalDist()) * 1e-12 + 1e-12));
            assertThat(avatar.getMaxDist()).isEqualTo(single.getMaxDist());
            assertThat(avatar.getAvgPace()).isEqualTo(single.getAvgPace());
            assertThat(avatar.getBestPace()).isEqualTo(single.getBestPace());
            assertThat(avatar.getTotalEntryCnt()).isEqualTo(single.getTotalEntryCnt());

            assertThat(avatar.getPrivacySetting()).usingRecursiveComparison().isEqualTo(single.getPrivacySetting());

            List<UserEquippedItemResponse> expectedItems = single.getEquippedItemList();
            assertThat(avatar.getEquippedItems()).hasSameSizeAs(expectedItems);
            for (int i = 0; i < expectedItems.size(); i++) {
                RandomAvatarResponse.EquippedItemDto actual = avatar.getEquippedItems().get(i);
                UserEquippedItemResponse expected = expectedItems.get(i);
                assertThat(actual.getItemId()).isEqualTo(expected.getItemId());
                assertThat(actual.getCategory()).isEqualTo(expected.getCategory());
                assertThat(actual.getSubcategory()).isEqualTo(expected.getSubcategory());
                assertThat(actual.getStyle()).isEqualTo(expected.getStyle());
                assertThat(actual.getBasePath()).isEqualTo(expected.getBasePath());
                assertThat(actual.getSpriteType()).isEqualTo(expected.getSpriteType());
            }
        }
    }

    @Test
    @DisplayName("분기별 값: 태그, 완성 스프라이트 우선, 세션 없음, 공개 설정 없음")
    void branchesAreHandled() {
        List<RandomAvatarResponse> avatars = showRoomService.getFriendAvatars(owner, 50);

        RandomAvatarResponse tagged = find(avatars, friendWithTags);
        assertThat(tagged.getPrivacySetting().getTags()).containsExactly("zeta", "alpha"); // 넣은 순서(id 순)

        RandomAvatarResponse sprite = find(avatars, friendWithSprite);
        assertThat(sprite.getEquippedItems()).hasSize(1);
        assertThat(sprite.getEquippedItems().get(0).getSpriteType()).isEqualTo("COMPLETE");
        assertThat(sprite.getEquippedItems().get(0).getBasePath()).isEqualTo("/sprites/done.png");

        RandomAvatarResponse noSessions = find(avatars, friendWithoutSessions);
        assertThat(noSessions.getTotalDist()).isZero();
        assertThat(noSessions.getAvgPace()).isZero();
        assertThat(noSessions.getTotalEntryCnt()).isZero();

        RandomAvatarResponse noPrivacy = find(avatars, friendWithoutPrivacy);
        assertThat(noPrivacy.getPrivacySetting().isGlobalPublic()).isTrue();
        assertThat(noPrivacy.getPrivacySetting().isShowAvgPace()).isTrue();

        RandomAvatarResponse composite = find(avatars, friends.get(4));
        assertThat(composite.getEquippedItems()).hasSize(3);
        assertThat(composite.getEquippedItems()).allMatch(item -> "COMPOSITE".equals(item.getSpriteType()));
    }

    @Test
    @DisplayName("친구가 2명이든 8명이든 요청 한 건이 보내는 SQL 수가 같다 (N+1 없음)")
    void statementCountDoesNotGrowWithFriendCount() {
        Statistics statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();

        statistics.clear();
        showRoomService.getFriendAvatars(owner, 2);
        long withTwo = statistics.getPrepareStatementCount();

        statistics.clear();
        showRoomService.getFriendAvatars(owner, 8);
        long withEight = statistics.getPrepareStatementCount();

        assertThat(withEight).isEqualTo(withTwo);
        assertThat(withEight).isLessThanOrEqualTo(7);
    }

    @Test
    @DisplayName("글로벌 쇼룸: 친구와 본인을 빼고, size 이하로, 중복 없이 나온다")
    void randomAvatarsExcludeFriendsAndSelf() {
        long stranger = newUser(10);
        long itemId = jdbc.queryForObject("SELECT item_id FROM boutique_items WHERE asset_key = 'test_body'", Long.class);
        equip(stranger, itemId, "bodies", "male", null);

        List<RandomAvatarResponse> avatars = showRoomService.getRandomAvatars(owner, 5);

        List<Long> ids = avatars.stream().map(RandomAvatarResponse::getUserId).toList();
        assertThat(ids).hasSizeLessThanOrEqualTo(5).doesNotHaveDuplicates();
        assertThat(ids).doesNotContain(owner).doesNotContainAnyElementsOf(friends);
        assertThat(ids).contains(stranger);
    }

    private RandomAvatarResponse find(List<RandomAvatarResponse> avatars, long userId) {
        return avatars.stream().filter(a -> a.getUserId() == userId).findFirst().orElseThrow();
    }
}
