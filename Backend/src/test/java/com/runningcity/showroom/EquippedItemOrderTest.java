package com.runningcity.showroom;

import com.runningcity.boutique.enums.ItemCategory;
import com.runningcity.showroom.dto.UserEquippedItemResponse;
import com.runningcity.showroom.dto.UserEquippedItemRow;
import com.runningcity.showroom.repository.EquippedItemRepository;
import com.runningcity.support.PostgresIntegrationTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 착장 목록은 몸 → 옷 → 머리카락 → 얼굴 순으로, 같은 분류 안에서는 소분류 이름 순으로 돌려준다.
 * 정렬식이 대문자('BODIES')와 비교하고 있어서 분류 순서가 적용되지 않았다.
 */
class EquippedItemOrderTest extends PostgresIntegrationTest {

    @Autowired
    EquippedItemRepository equippedItemRepository;

    private long equipNew(long userId, String category, String subcategory, String style, String key) {
        Long itemId = jdbc.queryForObject("""
                INSERT INTO boutique_items (category, subcategory, style, color, name, asset_key, base_path,
                                            rarity, price_cr, obtain_method)
                VALUES (?, ?, ?, NULL, ?, ?, ?, 'common', 0, 'store')
                RETURNING item_id
                """, Long.class, category, subcategory, style, key, key, "test/order/" + key);
        jdbc.update("INSERT INTO user_equipped_items (user_id, item_id, category, subcategory, style) VALUES (?, ?, ?, ?, ?)",
                userId, itemId, category, subcategory, style);
        return itemId;
    }

    /** 넣는 순서를 일부러 기대 순서와 반대로 한다. */
    private void equipAll(long user) {
        equipNew(user, "head", "eyes", "neutral", "order_eyes_" + user);
        equipNew(user, "hair", "afro", null, "order_hair_" + user);
        equipNew(user, "clothes", "tshirt", null, "order_tshirt_" + user);
        equipNew(user, "clothes", "shorts", null, "order_shorts_" + user);
        equipNew(user, "bodies", "male", null, "order_body_" + user);
    }

    @Test
    @DisplayName("단건 조회: 몸, 옷(shorts, tshirt), 머리카락, 얼굴 순이다")
    void singleUserOrder() {
        long user = newUser(1);
        equipAll(user);

        List<UserEquippedItemResponse> items = equippedItemRepository.findEquippedItemsByUserId(user);

        assertThat(items).extracting(i -> i.getCategory() + "/" + i.getSubcategory())
                .containsExactly("bodies/male", "clothes/shorts", "clothes/tshirt", "hair/afro", "head/eyes");
    }

    @Test
    @DisplayName("묶음 조회: 사용자별로 단건 조회와 같은 순서다")
    void batchOrderMatchesSingle() {
        long first = newUser(1);
        long second = newUser(1);
        equipAll(first);
        equipAll(second);

        List<UserEquippedItemRow> rows = equippedItemRepository.findEquippedItemRowsByUserIdIn(List.of(second, first));

        for (long user : List.of(first, second)) {
            assertThat(rows.stream().filter(r -> r.userId() == user).map(UserEquippedItemRow::category))
                    .containsExactly(ItemCategory.bodies, ItemCategory.clothes, ItemCategory.clothes,
                            ItemCategory.hair, ItemCategory.head);
        }
    }
}
