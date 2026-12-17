package com.lonelyzd.stockledger.domain;

import java.math.BigDecimal;

/**
 * 股票。tags 为库中存放的原始文本（逗号分隔，可为空），
 * 对外展示时由 Service 拆成列表。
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
        String createdAt) {
}
