package com.lonelyzd.stockledger.dto;

import java.math.BigDecimal;

/**
 * 按币种汇总的组合指标。
 */
public record Summary(
        String currency,
        BigDecimal marketValue,
        BigDecimal costAmount,
        BigDecimal unrealizedPnl,
        BigDecimal realizedPnl,
        BigDecimal dividendGross,
        BigDecimal dividendTax,
        BigDecimal dividendNet,
        BigDecimal totalPnl,
        BigDecimal buyCash,
        BigDecimal sellCash,
        BigDecimal feeTotal,
        BigDecimal commissionTotal,
        BigDecimal stampTaxTotal,
        BigDecimal otherFeeTotal,
        /** 净投入 = 累计买入支出 − 累计卖出净收入，与成本口径无关 */
        BigDecimal netInvest,
        /** 分红回本进度 = 累计分红净额 ÷ 净投入；净投入 ≤ 0 时为空 */
        BigDecimal dividendPayback,
        BigDecimal returnRate,
        int positionCount,
        int stockCount,
        int priceMissingCount) {
}
