package com.lonelyzd.stockledger.dto;

import com.lonelyzd.stockledger.domain.Dividend;
import com.lonelyzd.stockledger.domain.Trade;

import java.util.List;

/**
 * 组合视图：股票指标、按币种汇总、原始交易与分红。
 * costBasis 为当前生效的成本口径（average / diluted / dilutedDividend），供前端切换文案与说明。
 */
public record PortfolioResponse(
        List<StockMetrics> stocks,
        List<Summary> summary,
        List<Trade> trades,
        List<Dividend> dividends,
        String costBasis) {
}
