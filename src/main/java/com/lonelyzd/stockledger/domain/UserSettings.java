package com.lonelyzd.stockledger.domain;

import java.math.BigDecimal;

/**
 * 用户级费用参数，按市场维度存储：同一用户在每个市场各有一条记录。
 * ETF（基金）与股票（A股）的费率彼此独立，交易按股票所属市场匹配。
 * 费率一律以「百分比」存储：0.025 表示 0.025%，即万分之 2.5。
 */
public record UserSettings(
        long userId,
        String market,
        BigDecimal buyCommissionRate,
        BigDecimal sellCommissionRate,
        BigDecimal stampTaxRate,
        BigDecimal transferFeeRate,
        BigDecimal minCommission,
        boolean autoFee) {
}
