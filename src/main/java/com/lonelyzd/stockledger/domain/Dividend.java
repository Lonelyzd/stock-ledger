package com.lonelyzd.stockledger.domain;

import java.math.BigDecimal;

public record Dividend(
        Long id,
        Long stockId,
        String exDate,
        String payDate,
        BigDecimal perShare,
        long quantity,
        BigDecimal tax,
        String note,
        String createdAt) {
}
