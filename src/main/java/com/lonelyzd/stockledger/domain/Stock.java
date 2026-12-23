package com.lonelyzd.stockledger.domain;

import java.math.BigDecimal;

/**
 * 股票。tags 为库中存放的原始文本（逗号分隔，可为空），
 * 对外展示时由 Service 拆成列表。
 * group 是单选分组（如「养老仓」），dps 是预估每股年度分红（原币种），二者都可为空。
 * stopProfitPrice / stopLossPrice 是固定止盈价 / 止损价（原币种）；
 * stopProfitRatio / stopLossRatio 是按「分红摊薄每股成本 × 比例」换算目标价的比例（如 1.025）。
 * 每侧固定价与比例二选一，只做提示，不影响盈亏核算。
 */
public record Stock(
        Long id,
        String code,
        String name,
        String market,
        String currency,
        BigDecimal currentPrice,
        String priceDate,
        String note,
        String tags,
        String group,
        BigDecimal dps,
        String createdAt,
        BigDecimal stopProfitPrice,
        BigDecimal stopLossPrice,
        BigDecimal stopProfitRatio,
        BigDecimal stopLossRatio) {

    /** 兼容旧调用：不含止盈止损配置 */
    public Stock(Long id, String code, String name, String market, String currency,
                 BigDecimal currentPrice, String priceDate, String note, String tags,
                 String group, BigDecimal dps, String createdAt) {
        this(id, code, name, market, currency, currentPrice, priceDate, note, tags, group, dps, createdAt,
                null, null, null, null);
    }

    /** 兼容旧调用：只有固定止盈止损价，不含比例 */
    public Stock(Long id, String code, String name, String market, String currency,
                 BigDecimal currentPrice, String priceDate, String note, String tags,
                 String group, BigDecimal dps, String createdAt,
                 BigDecimal stopProfitPrice, BigDecimal stopLossPrice) {
        this(id, code, name, market, currency, currentPrice, priceDate, note, tags, group, dps, createdAt,
                stopProfitPrice, stopLossPrice, null, null);
    }
}
