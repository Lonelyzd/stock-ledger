package com.lonelyzd.stockledger.dto;

public record ImportResult(
        int importedStocks,
        int importedTrades,
        int importedDividends,
        int skipped) {
}
