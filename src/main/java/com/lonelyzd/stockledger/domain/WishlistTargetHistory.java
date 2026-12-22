package com.lonelyzd.stockledger.domain;

import java.math.BigDecimal;

/**
 * 心选目标参数变更留痕：每次新增 / 编辑 / 快捷改目标导致目标参数发生变化时自动追加一条。
 */
public record WishlistTargetHistory(
        Long id,
        Long wishlistId,
        String mode,
        BigDecimal targetBuyPrice,
        BigDecimal targetSellPrice,
        BigDecimal targetBuyYield,
        BigDecimal targetSellYield,
        BigDecimal dps,
        String note,
        String changedAt) {
}
