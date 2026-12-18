package com.lonelyzd.stockledger.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/** 分红覆盖目标的新增/修改请求 */
public record DividendGoalRequest(
        @NotBlank(message = "目标名称不能为空")
        @Size(max = 16, message = "目标名称最长 16 个字符")
        String name,

        @NotNull(message = "每月金额不能为空")
        @DecimalMin(value = "0.01", message = "每月金额必须大于 0")
        BigDecimal monthlyAmount) {
}
