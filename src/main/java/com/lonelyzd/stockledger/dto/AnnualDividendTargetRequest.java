package com.lonelyzd.stockledger.dto;

import jakarta.validation.constraints.DecimalMin;

import java.math.BigDecimal;

/** 年度收息目标（人民币）。传 null 表示清除目标。 */
public record AnnualDividendTargetRequest(
        @DecimalMin(value = "0", message = "年度收息目标不能为负")
        BigDecimal annualDividendTarget) {
}
