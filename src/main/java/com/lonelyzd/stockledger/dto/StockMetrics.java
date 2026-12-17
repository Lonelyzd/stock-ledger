package com.lonelyzd.stockledger.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * 单只股票的持仓与收益指标。金额均为原币种，保留 2 位小数。
 */
public record StockMetrics(
        Long id,
        String code,
        String name,
        String market,
        String currency,
        List<String> tags,
        BigDecimal currentPrice,
        String priceDate,
        long quantity,
        BigDecimal avgCost,
        BigDecimal costAmount,
        BigDecimal marketValue,
        boolean priceMissing,
        BigDecimal realizedPnl,
        BigDecimal dividendGross,
        BigDecimal dividendTax,
        BigDecimal dividendNet,
        BigDecimal unrealizedPnl,
        BigDecimal totalPnl,
        BigDecimal buyCash,
        BigDecimal sellCash,
        BigDecimal feeTotal,
        BigDecimal returnRate,
        boolean hasOpenPosition,
        int tradeCount,
        int dividendCount) {
}
