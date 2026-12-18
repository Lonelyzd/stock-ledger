package com.lonelyzd.stockledger.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 持仓分组视图：按 group 归并市值、成本、盈亏和年分红。
 * 未分组的股票归到「未分组」，排在最后。
 */
public record HoldingsGroupResponse(
        List<GroupSummary> groups,
        /** 已用过的分组名，供前端下拉框候选 */
        List<String> knownGroups,
        String ungroupedLabel) {

    public record GroupSummary(
            String group,
            int stockCount,
            Map<String, BigDecimal> marketValue,
            Map<String, BigDecimal> costAmount,
            Map<String, BigDecimal> totalPnl,
            Map<String, BigDecimal> annualDividend) {
    }
}
