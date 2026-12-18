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
        BigDecimal commissionTotal,
        BigDecimal stampTaxTotal,
        BigDecimal otherFeeTotal,
        /** 净投入 = 累计买入支出（含费用）− 累计卖出净收入（已扣费用），与成本口径无关 */
        BigDecimal netInvest,
        /** 分红回本进度 = 累计分红净额 ÷ 净投入；净投入 ≤ 0（已无净投入）时为空 */
        BigDecimal dividendPayback,
        BigDecimal returnRate,
        boolean hasOpenPosition,
        int tradeCount,
        int dividendCount,
        /** 持仓分组，空表示未分组 */
        String group,
        /** 预估每股年度分红（手填值，未填为空） */
        BigDecimal dps) {
}
