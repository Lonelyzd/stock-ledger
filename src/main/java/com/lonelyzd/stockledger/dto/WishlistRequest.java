package com.lonelyzd.stockledger.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * 新增 / 编辑心选（自选）的请求体，基础字段约束与 {@link StockRequest} 保持一致。
 *
 * <p>目标参数可选：{@code targetMode} 取 {@code price} 或 {@code yield}，留空默认 {@code price}；
 * 股息率一律为百分数数值（5 = 5%）。目标参数变化时服务端自动追加一条变更留痕。
 */
public record WishlistRequest(
        @NotBlank(message = "股票代码不能为空")
        @Size(max = 32, message = "股票代码过长")
        String code,

        @NotBlank(message = "股票名称不能为空")
        @Size(max = 64, message = "股票名称过长")
        String name,

        @Size(max = 16, message = "市场字段过长")
        String market,

        @Size(max = 8, message = "币种字段过长")
        String currency,

        @DecimalMin(value = "0", message = "现价不能为负")
        BigDecimal currentPrice,

        @Size(max = 10, message = "价格日期格式应为 YYYY-MM-DD")
        String priceDate,

        @Size(max = 500, message = "备注过长")
        String note,

        /** 心选分组，单选，空表示未分组 */
        @Size(max = 16, message = "分组名最长 16 个字符")
        String group,

        /** 预估每股年度分红（原币种） */
        @DecimalMin(value = "0", message = "每股分红不能为负")
        BigDecimal dps,

        /** 目标模式：price=按目标价，yield=按目标股息率 */
        @Size(max = 8, message = "目标模式不合法")
        String targetMode,

        @DecimalMin(value = "0", message = "目标买入价不能为负")
        BigDecimal targetBuyPrice,

        @DecimalMin(value = "0", message = "目标卖出价不能为负")
        BigDecimal targetSellPrice,

        @DecimalMin(value = "0", message = "目标买入股息率不能为负")
        BigDecimal targetBuyYield,

        @DecimalMin(value = "0", message = "目标卖出股息率不能为负")
        BigDecimal targetSellYield) {

    /** 兼容存量调用：仅基础字段，目标参数留空。 */
    public WishlistRequest(String code, String name, String market, String currency,
                           BigDecimal currentPrice, String priceDate, String note) {
        this(code, name, market, currency, currentPrice, priceDate, note,
                null, null, null, null, null, null, null);
    }
}
