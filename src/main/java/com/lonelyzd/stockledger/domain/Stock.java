package com.lonelyzd.stockledger.domain;

import java.math.BigDecimal;

public record Stock(
        Long id,
        String code,
        String name,
        String market,
        String currency,
        BigDecimal currentPrice,
        String priceDate,
        String note,
        String createdAt) {
}
