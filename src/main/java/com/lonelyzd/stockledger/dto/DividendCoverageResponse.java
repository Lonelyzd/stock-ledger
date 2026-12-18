package com.lonelyzd.stockledger.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * 分红覆盖：把每月固定生活支出设成目标，年化分红能覆盖多少就点亮多少。
 * progress 为 0~1，covered 等价于 progress >= 1。
 */
public record DividendCoverageResponse(
        BigDecimal cnyAnnualDividend,
        BigDecimal monthlyAverage,
        int coveredCount,
        int totalCount,
        /** 下一个待点亮目标的名字，全部点亮时为空 */
        String nextGoalName,
        /** 距离点亮下一个目标还差的年分红，全部点亮时为 0 */
        BigDecimal nextGap,
        List<GoalCoverage> goals) {

    public record GoalCoverage(
            Long id,
            String name,
            BigDecimal monthlyAmount,
            BigDecimal annualNeed,
            BigDecimal progress,
            boolean covered,
            BigDecimal gap) {
    }
}
