package com.lonelyzd.stockledger.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * 心选目标参数快捷设置请求（PATCH /api/wishlist/{id}/target）。
 * 股息率均为百分数数值（5 = 5%）；字段置空表示清除该目标。
 */
public record WishlistTargetRequest(
        @Size(max = 8, message = "目标模式不合法")
        String mode,

        @DecimalMin(value = "0", message = "目标买入价不能为负")
        BigDecimal targetBuyPrice,

        @DecimalMin(value = "0", message = "目标卖出价不能为负")
        BigDecimal targetSellPrice,

        @DecimalMin(value = "0", message = "目标买入股息率不能为负")
        BigDecimal targetBuyYield,

        @DecimalMin(value = "0", message = "目标卖出股息率不能为负")
        BigDecimal targetSellYield,

        @DecimalMin(value = "0", message = "每股分红不能为负")
        BigDecimal dps,

        @Size(max = 200, message = "备注过长")
        String note) {
}
