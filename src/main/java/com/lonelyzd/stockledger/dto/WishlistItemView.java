package com.lonelyzd.stockledger.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * 心选列表视图：心选记录 + 服务端计算的派生指标。
 *
 * <ul>
 *   <li>{@code currentYield}：当前股息率（%），现价与 DPS 均有效时才有值；</li>
 *   <li>{@code buyTargetPrice / sellTargetPrice}：按目标模式换算后的生效目标价；</li>
 *   <li>{@code buyGap / buyGapPct}：距买入目标价还差多少（目标价 − 现价）；大于或等于 0 表示现价已跌到
 *       或低于目标买入价（已到价），小于 0 表示现价仍高于目标买入价（还差）；</li>
 *   <li>{@code sellGap / sellGapPct}：距卖出目标价还差多少（目标价 − 现价）；小于或等于 0 表示现价已涨到
 *       或高于目标卖出价（已到价），大于 0 表示还有上涨空间；</li>
 *   <li>{@code valuationPercentile / valuationLow / valuationHigh / valuationDays}：估值水位，
 *       近 252 个交易日收盘价区间中的位置（0=最低，100=最高），数据不足为 null；</li>
 *   <li>{@code gridSource / gridTiers / gridAction / gridLabel / gridTierYield}：生效的股息率网格
 *       （custom 单股专属 / global 全局模板）与当前股息率所处档位；</li>
 *   <li>{@code buildPlan}：建仓规划（计划总投入、分批触发价与执行进度），未规划为 null。</li>
 * </ul>
 */
public record WishlistItemView(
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

        BigDecimal currentYield,
        BigDecimal buyTargetPrice,
        BigDecimal sellTargetPrice,
        BigDecimal buyGap,
        BigDecimal buyGapPct,
        BigDecimal sellGap,
        BigDecimal sellGapPct,

        BigDecimal valuationPercentile,
        BigDecimal valuationLow,
        BigDecimal valuationHigh,
        Integer valuationDays,

        String gridSource,
        List<WishlistYieldTier> gridTiers,
        String gridAction,
        String gridLabel,
        BigDecimal gridTierYield,

        /** 建仓规划派生视图；未规划为 null */
        WishlistBuildPlanView buildPlan) {
}
