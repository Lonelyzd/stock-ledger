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
 *   <li>当前可免税卖出股数（{@code exemptShares}）以 {@code today} 为基准，由两部分组成：
 *       <ul>
 *         <li><b>未参与过分红的股份</b>（买入日在所有除权日之后、或除权当时尚未持有、或当时持仓已被更早批次覆盖）：
 *             卖出不涉及股息红利税，<b>全部计入 {@code exemptShares}</b>，不受持股满 1 年限制
 *             （批次档位为 {@code "exempt"}、{@code dividendReceived=false}，并计入 {@code notEntitledShares}）；</li>
 *         <li><b>参与过分红的股份</b>：按 {@code today} 判定，{@code today} 严格晚于 {@code buyDate.plusYears(1)}
 *             才计入 {@code exemptShares}；恰好满 1 年仍按 10% 档（{@code midTermShares}），
 *             ≤ 1 个月归 {@code shortTermShares}（20% 档）。</li>
 *       </ul>
 *       整只股票没有任何分红记录时，所有剩余持仓都属于「未参与分红」，全部免税，并以 {@code noDividendRecord=true} 标记。</li>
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
        /* 分红覆盖事件：有效判定时点 → 本次分红股数；时点无法解析的单独记录，回放结束后按 FIFO 保守覆盖 */
        List<Event> events = new ArrayList<>();
        long undatedDividendQty = 0;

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
                    /* 除权日与到账日都无法解析：无法判定持有期，整笔按 20% 兜底；
                     * 当前持仓侧同样无法判断哪些股份参与过本次分红，回放结束后按 FIFO 保守视为参与过分红 */
                    unmatched = quantity;
                    dateAssumed = true;
                    undatedDividendQty += quantity;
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
                    /* 除权时点当时持有、且被本次分红覆盖到的股数 = quantity − unmatched */
                    long covered = quantity - unmatched;
                    if (covered > 0) {
                        events.add(new Event(judge, covered));
                    }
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

        /* 当前剩余批次：按时间顺序单次回放「交易 + 分红覆盖事件」，维护每个批次的剩余股数与
         * 其中「参与过分红」的前缀股数（entitledHead）。只有参与过分红的股份才涉及股息红利税：
         * 剩余批次中 entitled 股按持股期限分档（today 严格超过 1 年才免征），其余 qty − entitled 股
         * 从未参与分红，卖出不涉及股息红利税，全部计入 exemptShares，不受持股满 1 年限制。
         * 整只股票没有任何分红记录时 entitled 恒为 0，所有持仓自然全部免税。 */
        boolean noDividendRecord = dividends.isEmpty();
        Deque<Lot> current = new ArrayDeque<>();
        List<Event> timeline = new ArrayList<>(events);
        if (undatedDividendQty > 0) {
            /* 判定时点无法解析的分红：保守按 FIFO 覆盖，视为在全部交易之后发生 */
            timeline.add(new Event(null, undatedDividendQty));
        }
        timeline.sort(Comparator.comparing((Event e) -> e.date, Comparator.nullsLast(Comparator.naturalOrder())));
        int tradePos = 0;
        int eventPos = 0;
        while (tradePos < dated.size() || eventPos < timeline.size()) {
            Event ev = eventPos < timeline.size() ? timeline.get(eventPos) : null;
            DatedTrade tr = tradePos < dated.size() ? dated.get(tradePos) : null;
            /* 同一日期先处理交易（除权日当天买入不享有、当天卖出仍享有），再处理该日的分红覆盖 */
            boolean tradeFirst = tr != null && (ev == null || ev.date == null || !tr.date.isAfter(ev.date));
            if (tradeFirst) {
                if (SIDE_BUY.equals(tr.side)) {
                    current.addLast(new Lot(tr.date, tr.quantity));
                } else if (SIDE_SELL.equals(tr.side)) {
                    long remaining = tr.quantity;
                    while (remaining > 0 && !current.isEmpty()) {
                        Lot head = current.peekFirst();
                        long take = Math.min(remaining, head.remainingQty);
                        head.remainingQty -= take;
                        head.entitledHead = Math.max(0, head.entitledHead - take);
                        remaining -= take;
                        if (head.remainingQty <= 0) {
                            current.pollFirst();
                        }
                    }
                }
                tradePos++;
            } else {
                long cover = ev.qty;
                for (Lot lot : current) {
                    if (cover <= 0) {
                        break;
                    }
                    long uncovered = lot.remainingQty - lot.entitledHead;
                    long add = Math.min(cover, uncovered);
                    lot.entitledHead += add;
                    cover -= add;
                }
                eventPos++;
            }
        }

        List<DividendTaxExemptionResponse.BatchRow> batches = new ArrayList<>();
        long quantity = 0;
        long exemptShares = 0;
        long shortTermShares = 0;
        long midTermShares = 0;
        long notEntitledShares = 0;
        for (Lot lot : current) {
            long qty = lot.remainingQty;
            if (qty <= 0) {
                continue;
            }
            long entitled = Math.min(qty, lot.entitledHead);
            long notEntitled = qty - entitled;
            long days = ChronoUnit.DAYS.between(lot.buyDate, today);
            quantity += qty;
            notEntitledShares += notEntitled;
            /* 未参与分红的部分卖出不涉及股息红利税，恒计入可免税 */
            exemptShares += notEntitled;
            /* 同一批次若同时含「参与过分红」与「未参与分红」的股份，按整批一行列出：
             * tier 取参与分红部分的档位（entitled=0 时固定 exempt），exemptByToday 为整批均可免税时才为 true */
            if (entitled > 0) {
                String tier = tierAt(lot.buyDate, today);
                batches.add(new DividendTaxExemptionResponse.BatchRow(
                        lot.buyDate.toString(), qty, days, entitled, tier, TIER_EXEMPT.equals(tier)));
                if (TIER_EXEMPT.equals(tier)) {
                    exemptShares += entitled;
                } else if (TIER_SHORT.equals(tier)) {
                    shortTermShares += entitled;
                } else {
                    midTermShares += entitled;
                }
            } else {
                batches.add(new DividendTaxExemptionResponse.BatchRow(
                        lot.buyDate.toString(), qty, days, 0, TIER_EXEMPT, true));
            }
        }

        return new DividendTaxExemptionResponse.StockRow(
                stock.id(), stock.code(), stock.name(), stock.market(),
                normalizeCurrency(stock.currency()), stock.group(),
                quantity, quantity > 0, noDividendRecord,
                exemptShares, notEntitledShares, shortTermShares, midTermShares,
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
        /** 该剩余批次中「参与过分红」的前缀股数（FIFO 卖出先消耗这部分） */
        long entitledHead;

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

    /** 一次分红覆盖事件：在 {@code date}（除权日，回退到账日）当时持有、且被该次分红覆盖的股数 */
    private static final class Event {
        final LocalDate date;
        final long qty;

        Event(LocalDate date, long qty) {
            this.date = date;
            this.qty = qty;
        }
    }
}
