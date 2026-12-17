package com.lonelyzd.stockledger.dto;

import jakarta.validation.constraints.DecimalMin;

import java.math.BigDecimal;

/**
 * 持仓页内联修改现价。
 */
public record PriceRequest(
        @DecimalMin(value = "0", message = "现价不能为负")
        BigDecimal price,

        String priceDate) {
}
