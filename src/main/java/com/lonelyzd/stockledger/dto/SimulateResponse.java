package com.lonelyzd.stockledger.dto;

import java.math.BigDecimal;

/**
 * 模拟成交结果：返回模拟前后的持仓快照与这笔模拟交易的费用明细，不落库。
 */
public record SimulateResponse(
        String side,
        BigDecimal price,
        long quantity,
        BigDecimal amount,
        BigDecimal commission,
        BigDecimal stampTax,
        BigDecimal otherFee,
        BigDecimal feeTotal,
        Snapshot before,
        Snapshot after,
        BigDecimal avgCostDelta,
        BigDecimal marketValueDelta,
        BigDecimal realizedDelta) {

    /** 单个时点的持仓快照。avgCost 已含买入费用，可视为保本价。 */
    public record Snapshot(
            long quantity,
            BigDecimal avgCost,
            BigDecimal costAmount,
            BigDecimal marketValue,
            BigDecimal unrealizedPnl,
            BigDecimal realizedPnl) {
    }
}
