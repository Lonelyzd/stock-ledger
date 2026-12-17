package com.lonelyzd.stockledger.dto;

import com.lonelyzd.stockledger.domain.Dividend;
import com.lonelyzd.stockledger.domain.Trade;

import java.util.List;

public record PortfolioResponse(
        List<StockMetrics> stocks,
        List<Summary> summary,
        List<Trade> trades,
        List<Dividend> dividends) {
}
