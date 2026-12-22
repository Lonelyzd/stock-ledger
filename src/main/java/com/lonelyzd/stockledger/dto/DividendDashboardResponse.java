package com.lonelyzd.stockledger.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * 持有页看板聚合：年度分红测算 + 分红覆盖目标 + 分组分布 + 市场分布 + 年度收息目标进度 + 12 个月收息。
 * 共享同一份持仓快照，一次返回，前端持有页即可完整渲染。
 */
public record DividendDashboardResponse(
        DividendForecastResponse forecast,
        DividendCoverageResponse coverage,
        HoldingsGroupResponse groups,
        HoldingsMarketResponse markets,
        DividendTargetResponse target,
        List<MonthlyDividend> monthlyDividends) {

    /** 某月的收息汇总（人民币口径）：已到账与待发放分开，用于 12 个月柱状图 */
    public record MonthlyDividend(
            int month,
            String label,
            BigDecimal receivedNet,
            BigDecimal pendingNet,
            int count,
            int pendingCount) {
    }
}
