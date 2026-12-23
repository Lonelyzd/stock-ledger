package com.lonelyzd.stockledger.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * 心选建仓规划的派生视图（挂在 {@link WishlistItemView#buildPlan()}，未规划为 null）。
 *
 * <ul>
 *   <li>{@code totalAmount}：计划总投入（未单独填写时取各批计划金额合计）；</li>
 *   <li>{@code plannedAmount}：各批计划金额合计；</li>
 *   <li>{@code doneAmount / remainingAmount / progressPct}：已执行金额、剩余待建仓金额
 *       （不小于 0）、已执行金额占计划总投入的百分比（保留 1 位，封顶 100）；</li>
 *   <li>{@code totalCount / doneCount}：批次总数 / 已执行批次数；</li>
 *   <li>{@code nextPrice / nextAmount / nextGap / nextGapPct / nextIndex}：下一批（触发价最高的
 *       待执行批次）的触发价、计划金额、距现价差额（大于或等于 0 表示已到价）、差额百分比与下标；无待执行批次时为 null；</li>
 *   <li>{@code batches}：按触发价从高到低排列的批次视图。</li>
 * </ul>
 */
public record WishlistBuildPlanView(
        BigDecimal totalAmount,
        BigDecimal plannedAmount,
        String note,
        String updatedAt,
        int totalCount,
        int doneCount,
        BigDecimal doneAmount,
        BigDecimal remainingAmount,
        BigDecimal progressPct,
        BigDecimal nextPrice,
        BigDecimal nextAmount,
        BigDecimal nextGap,
        BigDecimal nextGapPct,
        Integer nextIndex,
        List<WishlistBuildBatchView> batches) {
}
