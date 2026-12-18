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
        BigDecimal returnRate,
        int positionCount,
        int stockCount,
        int priceMissingCount) {
}
