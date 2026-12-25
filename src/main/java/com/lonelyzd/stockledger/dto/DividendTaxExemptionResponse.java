package com.lonelyzd.stockledger.dto;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * A 股「分红税豁免」测算（只读聚合）：按 FIFO（先进先出）逐笔还原每批买入的持有期限，
 * 判断每次分红除权当时各批股票的适用税率，并给出当前可免税卖出的股数。
 *
 * <p><b>税率规则（按持股期限，含边界）：</b>
 * <ul>
 *   <li>持股 ≤ 1 个月（含）：按分红额 20% 计税；</li>
 *   <li>持股 &gt; 1 个月且 ≤ 1 年（含）：按分红额 10% 计税；</li>
 *   <li>持股 &gt; 1 年：免征分红税（0%）。</li>
 * </ul>
 *
 * <p><b>FIFO 还原：</b>交易按 {@code (trade_date, id)} 升序回放：买入入队批次
 * {@code (buyDate, remainingQty)}，卖出从队首依次扣减。每笔分红以其<b>除权日 {@code exDate}</b>
 * 为判定时点：当时 FIFO 队列里仍是持仓的批次，按 {@code buyDate} 与 {@code exDate} 的自然月 / 自然年比较
 * （{@code exDate ≤ buyDate.plusMonths(1)} → 20%；{@code exDate ≤ buyDate.plusYears(1)} → 10%；
 * 更早买入 → 0%），并按分红股数 FIFO 顺序覆盖各批次（不足部分按「无买入记录」兜底，按最高档 20% 计）。
 *
 * <p><b>当前可免税卖出股数</b>（{@code exemptShares} 等）：以 {@code today} 为基准，由两部分组成：
 * <ul>
 *   <li><b>未参与过分红的股份</b>（买入时不在任何一笔分红的除权日持仓内，或当时持仓已被更早批次覆盖）：
 *       卖出不涉及股息红利税，<b>全部计入 {@code exemptShares}</b>，不受持股满 1 年限制；</li>
 *   <li><b>参与过分红的股份</b>：{@code today} 已晚于 {@code buyDate.plusYears(1)}（持股严格超过 1 年）的股数
 *       计入 {@code exemptShares}；恰好满 1 年归 {@code midTermShares}（10% 档），≤ 1 个月归 {@code shortTermShares}（20% 档）。</li>
 * </ul>
 * 已清仓股票 {@code exemptShares = 0}，但历史分红判定仍会列出。
 *
 * <p><b>无分红记录股票</b>：整只股票没有任何分红记录时，所有剩余持仓都属于「未参与分红」，全部计入
 * {@code exemptShares}（{@code shortTermShares / midTermShares} 均为 0，批次档位统一为 {@code "exempt"}），
 * 并以 {@code noDividendRecord=true} 标记。
 *
 * <p>金额、股数按原币种统计，不做汇率折算；如需汇总按币种分组（{@code Map<currency, value>}）。
 */
public record DividendTaxExemptionResponse(
        /** 判定「今天」的日期（ISO yyyy-MM-dd），可免税股数以此为基准 */
        String today,
        /** 有交易或分红记录的股票数 */
        int stockCount,
        /** 当前持仓中、含有可免税卖出股数（exemptShares > 0）的股票数 */
        int exemptStockCount,
        /** 全部股票汇总（按币种分组，避免混币相加） */
        Totals totals,
        /** 按股票列出的判定明细（按可免税股数、免税节省额倒序，再按代码） */
        List<StockRow> stocks) {

    /** 全局汇总：计数为跨股票合计，金额按币种分组 */
    public record Totals(
            int stockCount,
            int dividendCount,
            /** 逐笔分红税前金额合计，按币种 */
            Map<String, BigDecimal> dividendGrossByCurrency,
            /** 按持股期限差异化规则应扣税额合计（估算），按币种 */
            Map<String, BigDecimal> estimatedTaxByCurrency,
            /** 相对 20% 顶格征收的节省额合计（估算），按币种 */
            Map<String, BigDecimal> taxSavedByCurrency,
            /** 用户手填的分红税合计（dividends.tax），按币种 */
            Map<String, BigDecimal> recordedTaxByCurrency,
            /** 当前可免税卖出股数合计（跨币种直接相加，仅作计数参考） */
            long exemptShares,
            /** 已分红记录中，除权日当时持股已满 1 年（免税）的股数合计 */
            long exemptDividendShares) {
    }

    /**
     * 单只股票的判定结果。
     *
     * @param dividends 每笔分红的差异化计税判定（按除权日、到账日倒序或正序排列，见实现说明）
     * @param batches   当前剩余持仓的 FIFO 批次（含买入日、剩余股数、截至今日是否已满 1 年）
     */
    public record StockRow(
            Long stockId,
            String code,
            String name,
            String market,
            String currency,
            String group,
            /** 当前持仓股数（FIFO 回放后的剩余合计） */
            long quantity,
            boolean hasOpenPosition,
            /** 整只股票没有任何分红记录时为 true：剩余持仓全部未参与分红，全部计入 exemptShares */
            boolean noDividendRecord,
            /** 当前可免税卖出股数 = 未参与分红的剩余股数 + 参与过分红且持股严格 > 1 年的剩余股数 */
            long exemptShares,
            /** 当前剩余持仓中「未参与过分红」的股数（卖出不涉及股息红利税，恒计入 exemptShares） */
            long notEntitledShares,
            /** 当前剩余批次中参与过分红、持股 ≤ 1 个月的股数（卖出将按 20% 档） */
            long shortTermShares,
            /** 当前剩余批次中参与过分红、持股 > 1 个月且 ≤ 1 年的股数（卖出将按 10% 档） */
            long midTermShares,
            /** 逐笔分红税前金额合计（估算按原币种） */
            BigDecimal dividendGross,
            /** 按持股期限规则应扣税额合计（估算，原币种） */
            BigDecimal estimatedTax,
            /** 相对 20% 顶格征收的节省额（估算，= gross × 20% − estimatedTax） */
            BigDecimal taxSaved,
            /** 用户手填分红税合计（dividends.tax 原币种） */
            BigDecimal recordedTax,
            /** 最近一次分红的除权日（用于展示「分红前持有」时点） */
            String lastExDate,
            /** 历史分红中除权日当时持股 > 1 年的股数合计（分红前持有已超 1 年） */
            long exemptDividendShares,
            List<DividendRow> dividends,
            List<BatchRow> batches) {
    }

    /**
     * 单笔分红的差异化计税判定行。
     *
     * @param tier1Shares       除权时持股 ≤ 1 个月的股数（20% 档）
     * @param tier2Shares       除权时持股 > 1 个月且 ≤ 1 年的股数（10% 档）
     * @param tier3Shares       除权时持股 > 1 年的股数（免税档）
     * @param unmatchedShares   分红股数中找不到对应买入批次的股数（含日期无法解析的整笔分红，按 20% 兜底）；
     *                          四档股数之和 = {@code quantity}
     * @param tier1Tax          20% 档（含无买入记录兜底部分）应扣税
     * @param tier2Tax          10% 档应扣税
     * @param estimatedTax      应扣税合计（估算）
     * @param taxSaved          相对 20% 顶格征收的节省额（估算 = gross × 20% − estimatedTax）
     * @param recordedTax       用户手填分红税（dividends.tax）
     * @param taxDiff           手填税与估算税的差额（recordedTax − estimatedTax）
     * @param dateAssumed       除权日缺失或非法时为 true：回退到账日判定（仍无法解析则整笔按 20% 兜底）
     */
    public record DividendRow(
            Long dividendId,
            String exDate,
            String payDate,
            BigDecimal perShare,
            long quantity,
            BigDecimal gross,
            long tier1Shares,
            long tier2Shares,
            long tier3Shares,
            long unmatchedShares,
            BigDecimal tier1Tax,
            BigDecimal tier2Tax,
            BigDecimal estimatedTax,
            BigDecimal taxSaved,
            BigDecimal recordedTax,
            BigDecimal taxDiff,
            /** 除权日缺失或非法时为 true：日期口径回退 / 兜底，见 Service 说明 */
            boolean dateAssumed) {
    }

    /**
     * 当前剩余持仓的一个 FIFO 批次（买入日期 + 剩余股数 + 截至今天的持有期限档位）。
     *
     * @param entitledQty  该剩余批次中「参与过分红」的股数（前缀部分）；{@code remainingQty - entitledQty} 股未参与分红，卖出不计税
     * @param holdingDays  截至 today 的持有自然日数
     * @param tier         截至 today 的档位：{@code "exempt"}（严格 > 1 年，或该批次未参与分红）/ {@code "mid"}（> 1 个月且 ≤ 1 年）/ {@code "short"}（≤ 1 个月）
     * @param exemptByToday 该批次截至 today 卖出是否可免分红税（未参与分红，或参与分红且严格超过 1 年）
     */
    public record BatchRow(
            String buyDate,
            long remainingQty,
            long holdingDays,
            /** 该剩余批次中参与过分红的股数（前缀部分）；为 0 表示整批未参与分红 */
            long entitledQty,
            String tier,
            boolean exemptByToday) {
    }
}
