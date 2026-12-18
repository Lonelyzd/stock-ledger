package com.lonelyzd.stockledger.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 分红日历：按「到账日」所在月份聚合分红记录，可跨年切换。
 * 金额按币种分组（Map 的 key 为币种），不做汇率折算，避免混币相加；
 * cnyNet / cnyPendingNet 只统计人民币口径，用于顶部汇总。
 * pending=true 表示到账日还没到（用户提前录入的分红方案），其余为已到账。
 */
public record DividendCalendarResponse(
        int year,
        String today,
        int todayMonth,
        /** 该年最早的年份下限，前端切换年份时用于禁用按钮；无记录时等于当前年 */
        int minYear,
        int maxYear,
        Totals totals,
        List<Month> months,
        List<StockRow> byStock) {

    public record Totals(
            int count,
            int pendingCount,
            int stockCount,
            Map<String, BigDecimal> grossByCurrency,
            Map<String, BigDecimal> taxByCurrency,
            Map<String, BigDecimal> netByCurrency,
            Map<String, BigDecimal> pendingNetByCurrency,
            BigDecimal cnyNet,
            BigDecimal cnyPendingNet,
            /** 月均净分红（人民币），按有分红的月份数平均 */
            BigDecimal monthlyAverage) {
    }

    public record Month(
            int month,
            String label,
            int count,
            int pendingCount,
            Map<String, BigDecimal> netByCurrency,
            BigDecimal cnyNet,
            List<Item> items) {
    }

    public record Item(
            Long id,
            Long stockId,
            String code,
            String name,
            String market,
            String currency,
            String exDate,
            String payDate,
            BigDecimal perShare,
            long quantity,
            BigDecimal gross,
            BigDecimal tax,
            BigDecimal net,
            boolean pending,
            String note) {
    }

    public record StockRow(
            Long stockId,
            String code,
            String name,
            String currency,
            int count,
            BigDecimal gross,
            BigDecimal tax,
            BigDecimal net,
            BigDecimal pendingNet) {
    }
}
