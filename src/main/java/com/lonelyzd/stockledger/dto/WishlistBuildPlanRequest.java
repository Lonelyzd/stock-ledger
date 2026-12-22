package com.lonelyzd.stockledger.dto;

import com.lonelyzd.stockledger.domain.WishlistBuildBatch;

import java.math.BigDecimal;
import java.util.List;

/**
 * 保存建仓规划请求（PUT /api/wishlist/{id}/build-plan）。
 *
 * <p>{@code totalAmount} 留空时以各批计划金额合计作为计划总投入；
 * {@code batches} 为空且未填总投入表示清空规划。批次按触发价降序保存。
 */
public record WishlistBuildPlanRequest(
        BigDecimal totalAmount,
        String note,
        List<WishlistBuildBatch> batches) {
}
