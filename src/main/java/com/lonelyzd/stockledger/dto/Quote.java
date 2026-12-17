package com.lonelyzd.stockledger.dto;

import java.math.BigDecimal;

/**
 * 行情快照，仅用于自动填充现价，不持久化除价格以外的字段。
 */
public record Quote(
        String code,
        String name,
        BigDecimal price,
        BigDecimal prevClose,
        BigDecimal changePercent,
        String secid) {
}
