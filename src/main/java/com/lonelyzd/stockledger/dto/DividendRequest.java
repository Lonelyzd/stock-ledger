package com.lonelyzd.stockledger.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record DividendRequest(
        @NotNull(message = "请选择股票")
        Long stockId,

        @Size(max = 10, message = "除权除息日格式应为 YYYY-MM-DD")
        String exDate,

        @NotBlank(message = "到账日期不能为空")
        String payDate,

        @NotNull(message = "每股分红不能为空")
        @DecimalMin(value = "0.000001", message = "每股分红必须大于 0")
        BigDecimal perShare,

        @NotNull(message = "股数不能为空")
        @Min(value = 1, message = "股数至少为 1")
        Long quantity,

        @DecimalMin(value = "0", message = "扣税金额不能为负")
        BigDecimal tax,

        @Size(max = 500, message = "备注过长")
        String note) {
}
