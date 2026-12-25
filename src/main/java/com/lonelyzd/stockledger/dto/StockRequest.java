package com.lonelyzd.stockledger.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

public record StockRequest(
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

        @Size(max = 8, message = "标签最多 8 个")
        List<@Size(max = 16, message = "单个标签最长 16 个字符") String> tags,

        /** 持仓分组，单选，空表示未分组 */
        @Size(max = 16, message = "分组名最长 16 个字符")
        String group,

        /** 预估每股年度分红（原币种），留空则由近 12 个月实收分红推算 */
        @DecimalMin(value = "0", message = "每股分红不能为负")
        BigDecimal dps,

        /** 固定止盈价（原币种），留空表示不提示或使用比例 */
        @DecimalMin(value = "0", message = "止盈价不能为负")
        BigDecimal stopProfitPrice,

        /** 固定止损价（原币种），留空表示不提示或使用比例 */
        @DecimalMin(value = "0", message = "止损价不能为负")
        BigDecimal stopLossPrice,

        /** 止盈比例（按分红摊薄每股成本的倍数，如 1.025），与固定止盈价二选一 */
        @DecimalMin(value = "0", message = "止盈比例不能为负")
        BigDecimal stopProfitRatio,

        /** 止损比例（按分红摊薄每股成本的倍数，前端默认 0.975），与固定止损价二选一 */
        @DecimalMin(value = "0", message = "止损比例不能为负")
        BigDecimal stopLossRatio) {

    /** 兼容旧调用（测试）：不含止盈止损配置 */
    public StockRequest(String code, String name, String market, String currency,
                        BigDecimal currentPrice, String priceDate, String note,
                        List<String> tags, String group, BigDecimal dps) {
        this(code, name, market, currency, currentPrice, priceDate, note, tags, group, dps,
                null, null, null, null);
    }

    /** 兼容旧调用：只有固定止盈止损价 */
    public StockRequest(String code, String name, String market, String currency,
                        BigDecimal currentPrice, String priceDate, String note,
                        List<String> tags, String group, BigDecimal dps,
                        BigDecimal stopProfitPrice, BigDecimal stopLossPrice) {
        this(code, name, market, currency, currentPrice, priceDate, note, tags, group, dps,
                stopProfitPrice, stopLossPrice, null, null);
    }
}
