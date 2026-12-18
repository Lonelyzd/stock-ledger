package com.lonelyzd.stockledger.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * 年度分红测算：把每只持仓的预估每股分红乘以股数，得到一整年的预期股息。
 * 币种不同不能直接相加，所以总额按币种分开给（annualDividendByCurrency）。
 */
public record DividendForecastResponse(
        Map<String, BigDecimal> annualDividendByCurrency,
        /** 人民币口径的年分红总额，用于股息率、倍数和覆盖测算 */
        BigDecimal cnyAnnualDividend,
        BigDecimal cnyMarketValue,
        /** 组合股息率 = 年分红 / 市值 */
        BigDecimal portfolioYield,
        /** 分红全部再投入，10 年后的资产倍数 */
        BigDecimal tenYearMultiple,
        BigDecimal monthlyAverage,
        /** 有预估值的股票只数 / 总只数 */
        int estimatedCount,
        int totalCount,
        List<StockForecast> stocks) {

    /**
     * dpsSource：manual=手填预估，actual=近 12 个月实收推算，none=无数据
     */
    public record StockForecast(
            Long id,
            String code,
            String name,
            String group,
            String currency,
            long quantity,
            BigDecimal dps,
            String dpsSource,
            BigDecimal annualDividend,
            BigDecimal marketValue,
            BigDecimal yieldRate) {
    }
}
