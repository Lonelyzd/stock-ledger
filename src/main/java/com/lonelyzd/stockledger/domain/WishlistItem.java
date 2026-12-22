package com.lonelyzd.stockledger.domain;

import java.math.BigDecimal;

/**
 * 心选（自选列表）中的一条记录。
 *
 * <p>心选只跟踪代码、名称、市场、现价、分组、预估每股分红（DPS）、目标参数与建仓规划，
 * 不产生持仓与流水；可一键转为持仓（走新增股票流程）。
 *
 * <p>目标买卖价支持双模式（{@code targetMode}）：
 * <ul>
 *   <li>{@code price}：按目标价，直接使用 {@code targetBuyPrice / targetSellPrice}；</li>
 *   <li>{@code yield}：按目标股息率，使用 {@code targetBuyYield / targetSellYield}，
 *       换算目标价 = dps × 100 ÷ 股息率（股息率以百分数数值存储，5 = 5%）。</li>
 * </ul>
 * {@code yieldGrid} 为单股专属股息率网格档位（JSON 数组），为空表示沿用全局模板。
 * {@code buildPlan} 为建仓规划 JSON（{@link WishlistBuildPlan}），为空表示未规划。
 */
public record WishlistItem(
        Long id,
        String code,
        String name,
        String market,
        String currency,
        BigDecimal currentPrice,
        String priceDate,
        String note,
        String createdAt,
        String group,
        BigDecimal dps,
        String targetMode,
        BigDecimal targetBuyPrice,
        BigDecimal targetSellPrice,
        BigDecimal targetBuyYield,
        BigDecimal targetSellYield,
        String yieldGrid,
        String buildPlan) {

    /** 兼容旧构造：无建仓规划。 */
    public WishlistItem(Long id, String code, String name, String market, String currency,
                        BigDecimal currentPrice, String priceDate, String note, String createdAt,
                        String group, BigDecimal dps, String targetMode, BigDecimal targetBuyPrice,
                        BigDecimal targetSellPrice, BigDecimal targetBuyYield,
                        BigDecimal targetSellYield, String yieldGrid) {
        this(id, code, name, market, currency, currentPrice, priceDate, note, createdAt, group,
                dps, targetMode, targetBuyPrice, targetSellPrice, targetBuyYield, targetSellYield,
                yieldGrid, null);
    }
}
