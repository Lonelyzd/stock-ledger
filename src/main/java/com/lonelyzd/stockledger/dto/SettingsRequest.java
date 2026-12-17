package com.lonelyzd.stockledger.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * 费率设置请求。费率单位为百分比：0.025 = 万分之 2.5。
 * market 标识该组费率归属的市场，服务端以 (user_id, market) 为唯一键覆盖写入，
 * 同一市场重复提交只会更新原记录，不会产生重复行。
 */
public record SettingsRequest(
        @NotBlank(message = "市场不能为空")
        @Size(max = 16, message = "市场名称不能超过 16 个字符")
        String market,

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
