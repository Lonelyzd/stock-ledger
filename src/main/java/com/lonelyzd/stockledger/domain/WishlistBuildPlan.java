package com.lonelyzd.stockledger.domain;

import java.math.BigDecimal;
import java.util.List;

/**
 * 心选标的的建仓规划：计划总投入 + 分批买入档位。
 *
 * <p>整块以 JSON 存于心选表 {@code build_plan} 列，为空表示未规划。
 * 批次按触发价从高到低排列；{@code totalAmount} 为空时以各批金额合计作为计划总投入。
 */
public record WishlistBuildPlan(
        BigDecimal totalAmount,
        String note,
        String updatedAt,
        List<WishlistBuildBatch> batches) {
}
