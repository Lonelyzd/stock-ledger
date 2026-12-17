package com.lonelyzd.stockledger.domain;

import java.math.BigDecimal;

/**
 * 用户级费用参数。费率一律以「百分比」存储：0.025 表示 0.025%，即万分之 2.5。
 */
public record UserSettings(
        long userId,
        BigDecimal buyCommissionRate,
        BigDecimal sellCommissionRate,
        BigDecimal stampTaxRate,
        BigDecimal transferFeeRate,
        BigDecimal minCommission,
        boolean autoFee) {
}
