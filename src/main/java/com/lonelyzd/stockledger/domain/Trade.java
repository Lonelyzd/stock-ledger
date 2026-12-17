package com.lonelyzd.stockledger.domain;

import java.math.BigDecimal;

public record Trade(
        Long id,
        Long stockId,
        String tradeDate,
        String side,
        BigDecimal price,
        long quantity,
        BigDecimal commission,
        BigDecimal stampTax,
        BigDecimal otherFee,
        String note,
        String createdAt) {
}
