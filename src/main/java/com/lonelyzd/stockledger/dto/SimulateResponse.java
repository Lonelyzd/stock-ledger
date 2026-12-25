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
        /**
         * 每股成本变化（已扣本笔手续费）= 模拟后每股成本 − 模拟前每股成本，保留 4 位小数。
         * 买入时手续费计入持仓成本会抬高每股成本；摊薄口径卖出时手续费冲减卖出净收入，
         * 同样影响每股成本；加权平均口径下卖出不改变每股成本，该值为 0.0000。
         * 模拟后清仓（无持仓成本）或模拟前无持仓时为空。
         */
        BigDecimal costPerShareDelta,
        /**
         * 本笔手续费本身对每股成本的影响 = 含本笔费用的每股成本 − 把本笔费用按 0 计的每股成本，保留 4 位小数。
         * 买入为正值（费用进成本抬高成本）；摊薄口径卖出为正或负取决于费用冲减回收的方向；
         * 加权平均口径下卖出不改变每股成本，该值为 0.0000。模拟后清仓时为空。
         */
        BigDecimal feeCostImpact,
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
