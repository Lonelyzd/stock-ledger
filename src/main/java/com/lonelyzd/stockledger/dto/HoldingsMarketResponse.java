package com.lonelyzd.stockledger.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 市场分布视图：按 market 归并市值、成本、盈亏与年分红。
 * 未填市场的股票归到「未分类」，排在最后。
 */
public record HoldingsMarketResponse(
        List<MarketSummary> markets,
        /** 已出现过的市场名，供前端筛选候选 */
        List<String> knownMarkets,
        String unclassifiedLabel) {

    public record MarketSummary(
            String market,
            int stockCount,
            Map<String, BigDecimal> marketValue,
            Map<String, BigDecimal> costAmount,
            Map<String, BigDecimal> totalPnl,
            Map<String, BigDecimal> annualDividend) {
    }
}
