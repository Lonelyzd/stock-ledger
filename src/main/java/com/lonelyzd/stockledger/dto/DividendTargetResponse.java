package com.lonelyzd.stockledger.dto;

import java.math.BigDecimal;

/**
 * 年度收息目标进度：目标金额（人民币，可空）+ 预计全年 + 本年到账 + 达成缺口。
 * 目标为空时其余字段仍返回组合的预计年分红与已收金额，便于前端展示测算。
 */
public record DividendTargetResponse(
        /** 年度收息目标（人民币），未设置为空 */
        BigDecimal annualTarget,
        /** 预计全年分红（人民币，来自年度分红测算） */
        BigDecimal estimatedAnnual,
        /** 本年到账分红净额（人民币） */
        BigDecimal receivedThisYear,
        /** 预计年内剩余待收 = max(0, 预计全年 − 本年到账) */
        BigDecimal remainingThisYear,
        /** 目标月均 = 目标 ÷ 12；未设置时为空 */
        BigDecimal targetMonthly,
        /** 距目标差额 = max(0, 目标 − 预计全年)；未设置时为空 */
        BigDecimal gap,
        /** 达成率 = 预计全年 ÷ 目标，保留 4 位；未设置时为空 */
        BigDecimal progress,
        /** 预计全年是否已达到目标 */
        boolean achieved,
        /** 按当前组合股息率推算，达成目标还差多少本金 = 差额 ÷ 组合股息率；无法计算时为空 */
        BigDecimal requiredPrincipal,
        /** 当前组合股息率（参考值） */
        BigDecimal portfolioYield) {
}
