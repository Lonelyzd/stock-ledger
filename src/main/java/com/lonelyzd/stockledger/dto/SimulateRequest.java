package com.lonelyzd.stockledger.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

/**
 * 模拟加仓 / 减仓的入参。费用留空时按账户当前市场费率自动试算，与真实下单口径一致。
 */
public record SimulateRequest(
        @NotBlank(message = "交易方向不能为空")
        String side,

        @NotNull(message = "价格不能为空")
        @DecimalMin(value = "0.000001", message = "价格必须大于 0")
        BigDecimal price,

        @NotNull(message = "数量不能为空")
        @Min(value = 1, message = "数量至少为 1 股")
        Long quantity,

        @DecimalMin(value = "0", message = "佣金不能为负")
        BigDecimal commission,

        @DecimalMin(value = "0", message = "印花税不能为负")
        BigDecimal stampTax,

        @DecimalMin(value = "0", message = "其他费用不能为负")
        BigDecimal otherFee) {
}
