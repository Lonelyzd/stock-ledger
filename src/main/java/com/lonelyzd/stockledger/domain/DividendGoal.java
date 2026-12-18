package com.lonelyzd.stockledger.domain;

import java.math.BigDecimal;

/**
 * 分红覆盖目标：把每月固定生活支出当作一条目标，年化分红能覆盖多少就点亮多少。
 * monthlyAmount 为该目标每月的支出金额（人民币口径）。
 */
public record DividendGoal(
        Long id,
        String name,
        BigDecimal monthlyAmount,
        int sortOrder) {
}
