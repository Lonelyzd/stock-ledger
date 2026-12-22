package com.lonelyzd.stockledger.dto;

import java.util.List;

/**
 * 股息率网格模板视图：档位列表 + 是否已自定义（false 表示内置默认模板）。
 */
public record WishlistGridResponse(List<WishlistYieldTier> tiers, boolean custom) {
}
