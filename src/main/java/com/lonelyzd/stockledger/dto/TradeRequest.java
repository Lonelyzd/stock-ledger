package com.lonelyzd.stockledger.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record TradeRequest(
        @NotNull(message = "请选择股票")
        Long stockId,

        @NotBlank(message = "交易方向不能为空")
        String side,

        @NotBlank(message = "成交日期不能为空")
        String tradeDate,

        @NotNull(message = "成交价不能为空")
        @DecimalMin(value = "0.000001", message = "成交价必须大于 0")
        BigDecimal price,

        @NotNull(message = "数量不能为空")
        @Min(value = 1, message = "数量至少为 1 股")
        Long quantity,

        @DecimalMin(value = "0", message = "佣金不能为负")
        BigDecimal commission,

        @DecimalMin(value = "0", message = "印花税不能为负")
        BigDecimal stampTax,

        @DecimalMin(value = "0", message = "其他费用不能为负")
        BigDecimal otherFee,

        @Size(max = 500, message = "备注过长")
        String note) {
}
