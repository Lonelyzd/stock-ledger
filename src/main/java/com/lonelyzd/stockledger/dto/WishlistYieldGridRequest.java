package com.lonelyzd.stockledger.dto;

import java.util.List;

/**
 * 股息率网格档位保存请求（全局模板 PUT /api/wishlist/yield-grid，
 * 单股专属 PUT /api/wishlist/{id}/yield-grid）。
 * 传空数组表示清空（单股清空后回到沿用全局模板）。
 */
public record WishlistYieldGridRequest(List<WishlistYieldTier> tiers) {
}
