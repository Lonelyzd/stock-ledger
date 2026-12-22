package com.lonelyzd.stockledger.dto;

import jakarta.validation.constraints.DecimalMin;

import java.math.BigDecimal;

/** 持仓列表快捷设置止盈 / 止损价（原币种），传 null 或 0 表示清除。 */
public record StockTargetsRequest(
        @DecimalMin(value = "0", message = "止盈价不能为负")
        BigDecimal stopProfitPrice,

        @DecimalMin(value = "0", message = "止损价不能为负")
        BigDecimal stopLossPrice) {
}
