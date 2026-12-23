package com.lonelyzd.stockledger.dto;

import jakarta.validation.constraints.DecimalMin;

import java.math.BigDecimal;

/**
 * 持仓列表快捷设置止盈 / 止损（原币种）。
 *
 * <p>每侧有两种配置方式，二选一：
 * <ul>
 *   <li>固定金额：stopProfitPrice / stopLossPrice；</li>
 *   <li>成本比例：stopProfitRatio / stopLossRatio，目标价 = 分红摊薄每股成本 × 比例（如 1.025）。</li>
 * </ul>
 * 传 null 或 0 表示清除该侧配置。
 */
public record StockTargetsRequest(
        @DecimalMin(value = "0", message = "止盈价不能为负")
        BigDecimal stopProfitPrice,

        @DecimalMin(value = "0", message = "止损价不能为负")
        BigDecimal stopLossPrice,

        @DecimalMin(value = "0", message = "止盈比例不能为负")
        BigDecimal stopProfitRatio,

        @DecimalMin(value = "0", message = "止损比例不能为负")
        BigDecimal stopLossRatio) {

    /** 兼容旧调用：只传固定止盈止损价 */
    public StockTargetsRequest(BigDecimal stopProfitPrice, BigDecimal stopLossPrice) {
        this(stopProfitPrice, stopLossPrice, null, null);
    }
}
