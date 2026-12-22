package com.lonelyzd.stockledger.dto;

import java.util.List;

/**
 * 心选列表响应：条目（含派生指标）、分组候选、内置未分组名称，以及生效的全局股息率网格模板。
 */
public record WishlistResponse(
        List<WishlistItemView> items,
        /** 已用过的分组名，供前端下拉框候选 */
        List<String> knownGroups,
        String ungroupedLabel,
        /** 全局股息率网格模板档位（未自定义时为内置默认模板） */
        List<WishlistYieldTier> yieldGrid,
        /** 全局模板是否已被用户自定义保存 */
        boolean yieldGridCustom) {
}
