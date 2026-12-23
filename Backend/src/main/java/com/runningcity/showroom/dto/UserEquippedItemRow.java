package com.runningcity.showroom.dto;

import com.runningcity.boutique.enums.ItemCategory;
import com.runningcity.boutique.enums.Style;
import com.runningcity.boutique.enums.SubCategory;

/** 여러 사용자의 착장을 한 번에 읽을 때 쓰는 한 줄. userId로 묶어 UserEquippedItemResponse로 바꾼다. */
public record UserEquippedItemRow(
        Long userId,
        Long equippedId,
        Long itemId,
        ItemCategory category,
        SubCategory subcategory,
        Style style,
        String basePath
) {
    public UserEquippedItemResponse toResponse() {
        return new UserEquippedItemResponse(equippedId, itemId, category, subcategory, style, basePath, "COMPOSITE");
    }
}
