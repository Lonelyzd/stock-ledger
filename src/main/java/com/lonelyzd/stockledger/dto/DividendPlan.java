package com.lonelyzd.stockledger.dto;

import java.math.BigDecimal;

/**
 * 外部数据源返回的一条分红方案（仅用于自动带入表单，不直接落库）。
 *
 * @param exDate      除权除息日，YYYY-MM-DD，可能为空
 * @param payDate     派息 / 到账日期，YYYY-MM-DD，可能为空
 * @param perShare    每股派息（税前），按股票计价货币计
 * @param planProfile 方案说明，如「10派256.00元(含税,扣税后230.40元)」
 * @param progress    实施进度，如「实施分配」
 * @param reportDate  报告期，A 股为 YYYY-MM-DD，港股为「2025末期」这类文本
 * @param recordDate  股权登记日，YYYY-MM-DD，可能为空
 * @param currency    每股派息的计价货币（CNY / HKD 等）
 */
public record DividendPlan(
        String exDate,
        String payDate,
        BigDecimal perShare,
        String planProfile,
        String progress,
        String reportDate,
        String recordDate,
        String currency) {
}
