package com.lonelyzd.stockledger.dto;

import java.math.BigDecimal;

/**
 * 建仓规划中单批的列表视图：批次原始参数 + 相对现价的触发距离与已执行金额。
 *
 * <ul>
 *   <li>{@code index}：批次在规划中的下标（按触发价从高到低，0 起）；</li>
 *   <li>{@code gap / gapPct}：触发价 − 现价；大于或等于 0 表示现价已跌到或低于触发价（已到价）；现价缺失为 null；</li>
 *   <li>{@code triggered}：现价 ≤ 触发价（gap ≥ 0，已到价，可执行）；</li>
 *   <li>{@code executedAmount}：该批已执行金额（成交价 × 成交股数，缺成交股数时按计划金额），未执行为 0。</li>
 * </ul>
 */
public record WishlistBuildBatchView(
        Integer index,
        BigDecimal price,
        BigDecimal amount,
        Integer quantity,
        String status,
        BigDecimal executedPrice,
        Integer executedQuantity,
        String executedAt,
        String note,
        BigDecimal gap,
        BigDecimal gapPct,
        boolean triggered,
        BigDecimal executedAmount) {
}
