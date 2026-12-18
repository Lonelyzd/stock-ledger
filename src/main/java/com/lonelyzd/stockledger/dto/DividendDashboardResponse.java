package com.lonelyzd.stockledger.dto;

/**
 * 分红看板聚合响应：年度分红测算 + 分红覆盖 + 持仓分组。
 * 三块共享同一份持仓快照，一次返回，前端一屏即可渲染。
 */
public record DividendDashboardResponse(
        DividendForecastResponse forecast,
        DividendCoverageResponse coverage,
        HoldingsGroupResponse groups) {
}
