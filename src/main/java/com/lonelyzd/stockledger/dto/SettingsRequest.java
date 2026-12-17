package com.lonelyzd.stockledger.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

/**
 * 费率设置请求。费率单位为百分比：0.025 = 万分之 2.5。
 */
public record SettingsRequest(
        @NotNull(message = "买入佣金费率不能为空")
        @DecimalMin(value = "0", message = "买入佣金费率不能为负")
        @DecimalMax(value = "5", message = "买入佣金费率不能超过 5%")
        BigDecimal buyCommissionRate,

        @NotNull(message = "卖出佣金费率不能为空")
        @DecimalMin(value = "0", message = "卖出佣金费率不能为负")
        @DecimalMax(value = "5", message = "卖出佣金费率不能超过 5%")
        BigDecimal sellCommissionRate,

        @NotNull(message = "印花税率不能为空")
        @DecimalMin(value = "0", message = "印花税率不能为负")
        @DecimalMax(value = "5", message = "印花税率不能超过 5%")
        BigDecimal stampTaxRate,

        @NotNull(message = "过户费率不能为空")
        @DecimalMin(value = "0", message = "过户费率不能为负")
        @DecimalMax(value = "5", message = "过户费率不能超过 5%")
        BigDecimal transferFeeRate,

        @NotNull(message = "最低佣金不能为空")
        @DecimalMin(value = "0", message = "最低佣金不能为负")
        @DecimalMax(value = "1000", message = "最低佣金不能超过 1000 元")
        BigDecimal minCommission,

        boolean autoFee) {
}
