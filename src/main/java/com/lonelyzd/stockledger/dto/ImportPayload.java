package com.lonelyzd.stockledger.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * JSON 备份导入结构，与 /api/export/json 导出的字段保持一致。
 */
public record ImportPayload(
        List<StockRow> stocks,
        List<TradeRow> trades,
        List<DividendRow> dividends) {

    public record StockRow(
            Long id,
            String code,
            String name,
            String market,
            String currency,
            BigDecimal currentPrice,
            String priceDate,
            String note,
            List<String> tags,
            String group,
            BigDecimal dps,
            BigDecimal stopProfitPrice,
            BigDecimal stopLossPrice,
            BigDecimal stopProfitRatio,
            BigDecimal stopLossRatio) {

        /** 兼容旧备份：只含固定止盈止损价 */
        public StockRow(Long id, String code, String name, String market, String currency,
                        BigDecimal currentPrice, String priceDate, String note, List<String> tags,
                        String group, BigDecimal dps, BigDecimal stopProfitPrice, BigDecimal stopLossPrice) {
            this(id, code, name, market, currency, currentPrice, priceDate, note, tags, group, dps,
                    stopProfitPrice, stopLossPrice, null, null);
        }
    }

    public record TradeRow(
            Long stockId,
            String tradeDate,
            String side,
            BigDecimal price,
            Long quantity,
            BigDecimal commission,
            BigDecimal stampTax,
            BigDecimal otherFee,
            String note) {
    }

    public record DividendRow(
            Long stockId,
            String exDate,
            String payDate,
            BigDecimal perShare,
            Long quantity,
            BigDecimal tax,
            String note) {
    }
}
