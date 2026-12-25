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
        BigDecimal dps,
        /** 止盈价（原币种）：固定金额，或按分红摊薄成本 × 比例换算后的生效目标价；空表示未设置 */
        BigDecimal stopProfitPrice,
        /** 止损价（原币种）：固定金额，或按分红摊薄成本 × 比例换算后的生效目标价；空表示未设置 */
        BigDecimal stopLossPrice,
        /** 距止盈价涨跌幅 = (止盈价 − 现价) ÷ 现价；未设置或无现价时为空 */
        BigDecimal stopProfitDistance,
        /** 距止损价涨跌幅 = (止损价 − 现价) ÷ 现价（负数）；未设置或无现价时为空 */
        BigDecimal stopLossDistance,
        /** 现价已达到或超过止盈价 */
        boolean stopProfitHit,
        /** 现价已达到或低于止损价 */
        boolean stopLossHit,
        /** 首次买入日期（最早一笔买入的成交日），没有买入记录时为空 */
        String firstBuyDate,
        /** 清仓日期：已清仓时为最后一次把持仓卖到 0 的成交日；持仓中为空 */
        String closedDate,
        /** 持有天数：已清仓时为 清仓日期 − 首次买入日期（自然日）；持仓中为空 */
        Integer holdingDays,
        /** 累计卖出均价 = 卖出总额 ÷ 卖出股数（未扣费用，4 位小数）；没有卖出记录时为空 */
        BigDecimal avgSellPrice,
        /** 止盈比例（按分红摊薄每股成本的倍数，如 1.025）；固定金额模式或未配置时为空 */
        BigDecimal stopProfitRatio,
        /** 止损比例（按分红摊薄每股成本的倍数，前端默认 0.975）；固定金额模式或未配置时为空 */
        BigDecimal stopLossRatio,
        /**
         * 分红摊薄每股成本 = (累计买入支出含费 − 累计卖出净收入 − 累计分红净额) ÷ 持股数（4 位小数），
         * 是比例模式换算目标价的依据；空仓或未配置比例时可为空。
         */
        BigDecimal dilutedDividendCost) {
}
