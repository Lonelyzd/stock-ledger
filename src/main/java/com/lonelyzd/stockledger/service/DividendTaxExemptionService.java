package com.lonelyzd.stockledger.service;

import com.lonelyzd.stockledger.domain.Dividend;
import com.lonelyzd.stockledger.domain.Stock;
import com.lonelyzd.stockledger.domain.Trade;
import com.lonelyzd.stockledger.dto.DividendTaxExemptionResponse;
import com.lonelyzd.stockledger.repo.PortfolioRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * A 股「分红税豁免」测算：按 FIFO 逐笔还原每批买入的持有期限，判断每次分红除权当时各批股票适用
 * 的税率（≤1 个月 20% / &gt;1 个月且 ≤1 年 10% / &gt;1 年免征），并给出当前可免税卖出的股数。
 *
 * <p>只读聚合，不落库；不改表结构。金额按股票原币种统计，不做汇率折算。
 *
 * <p>口径约定：
 * <ul>
 *   <li>持有期限用自然月 / 自然年比较（{@code plusMonths(1)} / {@code plusYears(1)}），不是固定 30 / 365 天。</li>
 *   <li>分红资格以除权日 {@code exDate} 为判定时点：只计入 {@code tradeDate < exDate} 的买卖
 *       （除权日当天买入不享有本次分红，当天卖出仍享有）。除权日缺失或非法时回退到账日 {@code payDate}
 *       并标记 {@code dateAssumed=true}；两者都无法解析时按最高档 20% 兜底。</li>
 *   <li>分红股数按 FIFO 顺序覆盖当时仍持有的批次（先覆盖最早买入的批次），覆盖不足的部分
 *       计入 {@code unmatchedShares} 并按 20% 兜底。</li>
 *   <li>当前可免税卖出股数（{@code exemptShares}）以 {@code today} 为基准：剩余 FIFO 批次中
 *       {@code today} 严格晚于 {@code buyDate.plusYears(1)} 的股数；恰好满 1 年仍按 10% 档（{@code midTermShares}）。
 *       <b>例外</b>：整只股票没有任何分红记录时，不存在股息红利税扣缴问题，其当前剩余持仓全部计入
 *       {@code exemptShares}（不受持股满 1 年限制，{@code shortTermShares / midTermShares} 均为 0，
 *       批次档位统一为 {@code "exempt"}），并以 {@code noDividendRecord=true} 标记。</li>
 * </ul>
 */
@Service
public class DividendTaxExemptionService {

    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final BigDecimal TWENTY_PERCENT = new BigDecimal("0.20");
    private static final BigDecimal TEN_PERCENT = new BigDecimal("0.10");
    private static final String CNY = "CNY";
    private static final String SIDE_BUY = "buy";
    private static final String SIDE_SELL = "sell";
    private static final String TIER_SHORT = "short";
    private static final String TIER_MID = "mid";
    private static final String TIER_EXEMPT = "exempt";

    private final PortfolioRepository repo;

    public DividendTaxExemptionService(PortfolioRepository repo) {
        this.repo = repo;
    }

    public DividendTaxExemptionResponse taxExemption(long userId) {
        return taxExemption(userId, LocalDate.now());
    }

    /** 显式传入「今天」，便于单测固定时点；业务调用走上面的重载。 */
    DividendTaxExemptionResponse taxExemption(long userId, LocalDate today) {
        List<Stock> stocks = repo.findAllStocks(userId);
        List<DividendTaxExemptionResponse.StockRow> rows = new ArrayList<>();
        Map<String, BigDecimal> grossByCurrency = new TreeMap<>();
        Map<String, BigDecimal> estimatedByCurrency = new TreeMap<>();
        Map<String, BigDecimal> savedByCurrency = new TreeMap<>();
        Map<String, BigDecimal> recordedByCurrency = new TreeMap<>();
        int dividendCount = 0;
        long totalExemptShares = 0;
        long totalExemptDividendShares = 0;
        int exemptStockCount = 0;

        for (Stock stock : stocks) {
            List<Trade> trades = repo.findTradesByStock(userId, stock.id());
            List<Dividend> dividends = repo.findDividendsByStock(userId, stock.id());
            if (trades.isEmpty() && dividends.isEmpty()) {
                continue;
            }
            DividendTaxExemptionResponse.StockRow row = computeStock(stock, trades, dividends, today);
            rows.add(row);

            String currency = normalizeCurrency(stock.currency());
            add(grossByCurrency, currency, row.dividendGross());
            add(estimatedByCurrency, currency, row.estimatedTax());
            add(savedByCurrency, currency, row.taxSaved());
            add(recordedByCurrency, currency, row.recordedTax());
            dividendCount += row.dividends().size();
            totalExemptShares += row.exemptShares();
            totalExemptDividendShares += row.exemptDividendShares();
            if (row.exemptShares() > 0) {
                exemptStockCount++;
            }
        }

        rows.sort(Comparator
                .comparingLong((DividendTaxExemptionResponse.StockRow r) -> r.exemptShares()).reversed()
                .thenComparing(DividendTaxExemptionResponse.StockRow::taxSaved, Comparator.reverseOrder())
                .thenComparing(DividendTaxExemptionResponse.StockRow::code, Comparator.nullsLast(Comparator.naturalOrder())));

        scale(grossByCurrency);
        scale(estimatedByCurrency);
        scale(savedByCurrency);
        scale(recordedByCurrency);

        DividendTaxExemptionResponse.Totals totals = new DividendTaxExemptionResponse.Totals(
                rows.size(), dividendCount,
                grossByCurrency, estimatedByCurrency, savedByCurrency, recordedByCurrency,
                totalExemptShares, totalExemptDividendShares);

        return new DividendTaxExemptionResponse(today.toString(), rows.size(), exemptStockCount, totals, rows);
    }

    private DividendTaxExemptionResponse.StockRow computeStock(Stock stock, List<Trade> trades, List<Dividend> dividends, LocalDate today) {
        /* 逐笔解析交易日期，非法日期直接跳过，避免脏数据打断 FIFO 回放 */
        List<DatedTrade> dated = new ArrayList<>();
        for (Trade t : trades) {
            LocalDate date = parse(t.tradeDate());
            if (date == null) {
                continue;
            }
            String side = normalizeSide(t.side());
            if (side == null || t.quantity() <= 0) {
                continue;
            }
            dated.add(new DatedTrade(date, side, t.quantity()));
        }

        /* 逐笔分红判定 */
        List<DividendTaxExemptionResponse.DividendRow> dividendRows = new ArrayList<>();
        BigDecimal totalGross = ZERO;
        BigDecimal totalEstimated = ZERO;
        BigDecimal totalSaved = ZERO;
        BigDecimal totalRecorded = ZERO;
        long exemptDividendShares = 0;
        String lastExDate = null;
        LocalDate lastExLocal = null;

        for (Dividend d : dividends) {
            LocalDate exLocal = parse(d.exDate());
            LocalDate judge = exLocal;
            boolean dateAssumed = false;
            if (judge == null) {
                judge = parse(d.payDate());
                if (judge != null) {
                    dateAssumed = true;
                }
            }
            long quantity = d.quantity();
            BigDecimal perShare = nullToZero(d.perShare());
            BigDecimal gross = perShare.multiply(BigDecimal.valueOf(quantity)).setScale(2, RoundingMode.HALF_UP);
            BigDecimal recordedTax = nullToZero(d.tax()).setScale(2, RoundingMode.HALF_UP);

            long tier1 = 0;
            long tier2 = 0;
            long tier3 = 0;
            long unmatched = 0;

            if (quantity > 0) {
                if (judge == null) {
                    /* 除权日与到账日都无法解析：无法判定持有期，整笔按 20% 兜底 */
                    unmatched = quantity;
                    dateAssumed = true;
                } else {
                    Deque<Lot> entitled = lotsAt(dated, judge);
                    long remaining = quantity;
                    while (remaining > 0 && !entitled.isEmpty()) {
                        Lot lot = entitled.pollFirst();
                        long take = Math.min(remaining, lot.remainingQty);
                        String tier = tierAt(lot.buyDate, judge);
                        if (TIER_EXEMPT.equals(tier)) {
                            tier3 += take;
                        } else if (TIER_MID.equals(tier)) {
                            tier2 += take;
                        } else {
                            tier1 += take;
                        }
                        remaining -= take;
                    }
                    unmatched = remaining;
                }
            }

            BigDecimal tier1Tax = taxOf(perShare, tier1 + unmatched, TWENTY_PERCENT);
            BigDecimal tier2Tax = taxOf(perShare, tier2, TEN_PERCENT);
            BigDecimal estimated = tier1Tax.add(tier2Tax).setScale(2, RoundingMode.HALF_UP);
            BigDecimal saved = taxOf(perShare, quantity, TWENTY_PERCENT).subtract(estimated)
                    .setScale(2, RoundingMode.HALF_UP);
            BigDecimal diff = recordedTax.subtract(estimated).setScale(2, RoundingMode.HALF_UP);

            dividendRows.add(new DividendTaxExemptionResponse.DividendRow(
                    d.id(), d.exDate(), d.payDate(),
                    perShare.setScale(6, RoundingMode.HALF_UP), quantity, gross,
                    tier1, tier2, tier3, unmatched, tier1Tax, tier2Tax, estimated, saved, recordedTax, diff, dateAssumed));

            totalGross = totalGross.add(gross);
            totalEstimated = totalEstimated.add(estimated);
            totalSaved = totalSaved.add(saved);
            totalRecorded = totalRecorded.add(recordedTax);
            exemptDividendShares += tier3;

            if (judge != null && (lastExLocal == null || !judge.isBefore(lastExLocal))) {
                lastExLocal = judge;
                String exText = d.exDate();
                lastExDate = (exText != null && !exText.isBlank()) ? exText.trim() : d.payDate();
            }
        }

        /* 分红行按有效日期倒序（最近在上），无日期排在最后 */
        dividendRows.sort(Comparator
                .comparing((DividendTaxExemptionResponse.DividendRow r) -> {
                    LocalDate ex = parse(r.exDate());
                    return ex != null ? ex : parse(r.payDate());
                }, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(DividendTaxExemptionResponse.DividendRow::dividendId, Comparator.nullsLast(Comparator.reverseOrder())));

        /* 当前剩余批次：回放全部交易（不限日期），得到截至今天的 FIFO 队列。
         * 没有分红记录的股票不涉及股息红利税，剩余持仓全部视为可免税卖出，不受持股满 1 年限制。 */
        boolean noDividendRecord = dividends.isEmpty();
        Deque<Lot> current = lotsAt(dated, null);
        List<DividendTaxExemptionResponse.BatchRow> batches = new ArrayList<>();
        long quantity = 0;
        long exemptShares = 0;
        long shortTermShares = 0;
        long midTermShares = 0;
        for (Lot lot : current) {
            long qty = lot.remainingQty;
            if (qty <= 0) {
                continue;
            }
            String tier = noDividendRecord ? TIER_EXEMPT : tierAt(lot.buyDate, today);
            long days = ChronoUnit.DAYS.between(lot.buyDate, today);
            boolean exempt = noDividendRecord || TIER_EXEMPT.equals(tier);
            batches.add(new DividendTaxExemptionResponse.BatchRow(
                    lot.buyDate.toString(), qty, days, tier, exempt));
            quantity += qty;
            if (exempt) {
                exemptShares += qty;
            } else if (TIER_SHORT.equals(tier)) {
                shortTermShares += qty;
            } else {
                midTermShares += qty;
            }
        }

        return new DividendTaxExemptionResponse.StockRow(
                stock.id(), stock.code(), stock.name(), stock.market(),
                normalizeCurrency(stock.currency()), stock.group(),
                quantity, quantity > 0, noDividendRecord,
                exemptShares, shortTermShares, midTermShares,
                totalGross.setScale(2, RoundingMode.HALF_UP),
                totalEstimated.setScale(2, RoundingMode.HALF_UP),
                totalSaved.setScale(2, RoundingMode.HALF_UP),
                totalRecorded.setScale(2, RoundingMode.HALF_UP),
                lastExDate, exemptDividendShares,
                dividendRows, batches);
    }

    /**
     * 回放交易得到 FIFO 批次队列。
     *
     * @param beforeExclusive 非空时只处理 {@code tradeDate < beforeExclusive} 的交易（分红除权时点口径）；
     *                        为 null 时处理全部交易（当前持仓口径）
     */
    private static Deque<Lot> lotsAt(List<DatedTrade> trades, LocalDate beforeExclusive) {
        Deque<Lot> lots = new ArrayDeque<>();
        for (DatedTrade trade : trades) {
            if (beforeExclusive != null && !trade.date.isBefore(beforeExclusive)) {
                continue;
            }
            if (SIDE_BUY.equals(trade.side)) {
                lots.addLast(new Lot(trade.date, trade.quantity));
            } else if (SIDE_SELL.equals(trade.side)) {
                long remaining = trade.quantity;
                while (remaining > 0 && !lots.isEmpty()) {
                    Lot head = lots.peekFirst();
                    long take = Math.min(remaining, head.remainingQty);
                    head.remainingQty -= take;
                    remaining -= take;
                    if (head.remainingQty <= 0) {
                        lots.pollFirst();
                    }
                }
            }
        }
        return lots;
    }

    /**
     * 按持股期限划分档位（含边界）：
     * {@code date ≤ buyDate.plusMonths(1)} → short（20%）；
     * {@code date ≤ buyDate.plusYears(1)} → mid（10%）；
     * 更晚 → exempt（免征）。
     */
    static String tierAt(LocalDate buyDate, LocalDate date) {
        if (!date.isAfter(buyDate.plusMonths(1))) {
            return TIER_SHORT;
        }
        if (!date.isAfter(buyDate.plusYears(1))) {
            return TIER_MID;
        }
        return TIER_EXEMPT;
    }

    private static BigDecimal taxOf(BigDecimal perShare, long shares, BigDecimal rate) {
        if (shares <= 0 || perShare.signum() <= 0) {
            return ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return perShare.multiply(BigDecimal.valueOf(shares)).multiply(rate).setScale(2, RoundingMode.HALF_UP);
    }

    private static String normalizeSide(String side) {
        if (side == null) {
            return null;
        }
        String value = side.trim().toLowerCase();
        if (SIDE_BUY.equals(value) || "买入".equals(side.trim())) {
            return SIDE_BUY;
        }
        if (SIDE_SELL.equals(value) || "卖出".equals(side.trim())) {
            return SIDE_SELL;
        }
        return null;
    }

    private static String normalizeCurrency(String currency) {
        return (currency == null || currency.isBlank()) ? CNY : currency.trim().toUpperCase();
    }

    private static LocalDate parse(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(text.trim());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static void scale(Map<String, BigDecimal> map) {
        map.replaceAll((k, v) -> v.setScale(2, RoundingMode.HALF_UP));
    }

    private static void add(Map<String, BigDecimal> map, String key, BigDecimal value) {
        map.merge(key, nullToZero(value), BigDecimal::add);
    }

    private static BigDecimal nullToZero(BigDecimal value) {
        return value == null ? ZERO : value;
    }

    private static final class Lot {
        final LocalDate buyDate;
        long remainingQty;

        Lot(LocalDate buyDate, long remainingQty) {
            this.buyDate = buyDate;
            this.remainingQty = remainingQty;
        }
    }

    private static final class DatedTrade {
        final LocalDate date;
        final String side;
        final long quantity;

        DatedTrade(LocalDate date, String side, long quantity) {
            this.date = date;
            this.side = side;
            this.quantity = quantity;
        }
    }
}
