package com.lonelyzd.stockledger.service;

import com.lonelyzd.stockledger.domain.Dividend;
import com.lonelyzd.stockledger.domain.Stock;
import com.lonelyzd.stockledger.dto.DividendCalendarResponse;
import com.lonelyzd.stockledger.repo.PortfolioRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 分红日历：把分红记录按到账月份铺到 12 个月上，并给出年度/个股汇总。
 * 只读聚合，不落库；金额按原币种分组，不做汇率折算。
 */
@Service
public class DividendCalendarService {

    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final String CNY = "CNY";
    private static final DateTimeFormatter MONTH_LABEL = DateTimeFormatter.ofPattern("M月");

    private final PortfolioRepository repo;

    public DividendCalendarService(PortfolioRepository repo) {
        this.repo = repo;
    }

    public DividendCalendarResponse calendar(long userId, Integer year) {
        return calendar(userId, year, LocalDate.now());
    }

    /** 显式传入“今天”，便于单测固定时点；业务调用走上面的重载。 */
    DividendCalendarResponse calendar(long userId, Integer year, LocalDate today) {
        int targetYear = year == null ? today.getYear() : year;

        Map<Long, Stock> stocks = new HashMap<>();
        for (Stock s : repo.findAllStocks(userId)) {
            stocks.put(s.id(), s);
        }
        List<Dividend> dividends = repo.findAllDividends(userId);

        int minYear = today.getYear();
        int maxYear = today.getYear();
        for (Dividend d : dividends) {
            LocalDate date = resolveDate(d);
            if (date == null) {
                continue;
            }
            minYear = Math.min(minYear, date.getYear());
            maxYear = Math.max(maxYear, date.getYear());
        }

        List<DividendCalendarResponse.Item> items = new ArrayList<>();
        for (Dividend d : dividends) {
            LocalDate date = resolveDate(d);
            if (date == null || date.getYear() != targetYear) {
                continue;
            }
            Stock stock = stocks.get(d.stockId());
            BigDecimal gross = nullToZero(d.perShare()).multiply(BigDecimal.valueOf(d.quantity()))
                    .setScale(2, RoundingMode.HALF_UP);
            BigDecimal tax = nullToZero(d.tax()).setScale(2, RoundingMode.HALF_UP);
            BigDecimal net = gross.subtract(tax).setScale(2, RoundingMode.HALF_UP);
            boolean pending = date.isAfter(today);
            items.add(new DividendCalendarResponse.Item(
                    d.id(), d.stockId(),
                    stock == null ? "" : stock.code(),
                    stock == null ? "已删除股票" : stock.name(),
                    stock == null ? "" : stock.market(),
                    stock == null ? CNY : stock.currency(),
                    d.exDate(), d.payDate(),
                    nullToZero(d.perShare()).setScale(6, RoundingMode.HALF_UP),
                    d.quantity(), gross, tax, net, pending, d.note()));
        }
        /* 按实际归档日排序：到账日优先，缺失时用除权日，避免 null 到账日把排序打乱 */
        items.sort(Comparator.comparing((DividendCalendarResponse.Item i) -> {
                    LocalDate pay = parse(i.payDate());
                    return pay != null ? pay : parse(i.exDate());
                }, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(DividendCalendarResponse.Item::net, Comparator.reverseOrder()));

        Map<Integer, List<DividendCalendarResponse.Item>> grouped = new LinkedHashMap<>();
        for (int m = 1; m <= 12; m++) {
            grouped.put(m, new ArrayList<>());
        }
        for (DividendCalendarResponse.Item item : items) {
            LocalDate date = parse(item.payDate());
            if (date == null) {
                date = parse(item.exDate());
            }
            int month = date != null ? date.getMonthValue() : 1;
            grouped.get(month).add(item);
        }

        List<DividendCalendarResponse.Month> months = new ArrayList<>();
        Map<String, BigDecimal> grossByCurrency = new TreeMap<>();
        Map<String, BigDecimal> taxByCurrency = new TreeMap<>();
        Map<String, BigDecimal> netByCurrency = new TreeMap<>();
        Map<String, BigDecimal> pendingNetByCurrency = new TreeMap<>();
        BigDecimal cnyNet = ZERO;
        BigDecimal cnyPendingNet = ZERO;
        int pendingCount = 0;
        int activeMonths = 0;

        for (Map.Entry<Integer, List<DividendCalendarResponse.Item>> entry : grouped.entrySet()) {
            int month = entry.getKey();
            List<DividendCalendarResponse.Item> monthItems = entry.getValue();
            Map<String, BigDecimal> monthNet = new TreeMap<>();
            BigDecimal monthCnyNet = ZERO;
            int monthPending = 0;
            for (DividendCalendarResponse.Item item : monthItems) {
                add(monthNet, item.currency(), item.net());
                add(grossByCurrency, item.currency(), item.gross());
                add(taxByCurrency, item.currency(), item.tax());
                add(netByCurrency, item.currency(), item.net());
                if (CNY.equalsIgnoreCase(item.currency())) {
                    monthCnyNet = monthCnyNet.add(item.net());
                    cnyNet = cnyNet.add(item.net());
                }
                if (item.pending()) {
                    monthPending++;
                    pendingCount++;
                    add(pendingNetByCurrency, item.currency(), item.net());
                    if (CNY.equalsIgnoreCase(item.currency())) {
                        cnyPendingNet = cnyPendingNet.add(item.net());
                    }
                }
            }
            monthNet.replaceAll((k, v) -> v.setScale(2, RoundingMode.HALF_UP));
            if (!monthItems.isEmpty()) {
                activeMonths++;
            }
            months.add(new DividendCalendarResponse.Month(
                    month, LocalDate.of(targetYear, month, 1).format(MONTH_LABEL),
                    monthItems.size(), monthPending, monthNet,
                    monthCnyNet.setScale(2, RoundingMode.HALF_UP), monthItems));
        }

        scale(grossByCurrency);
        scale(taxByCurrency);
        scale(netByCurrency);
        scale(pendingNetByCurrency);

        BigDecimal monthlyAverage = activeMonths > 0
                ? cnyNet.divide(BigDecimal.valueOf(activeMonths), 2, RoundingMode.HALF_UP)
                : ZERO;

        DividendCalendarResponse.Totals totals = new DividendCalendarResponse.Totals(
                items.size(), pendingCount, (int) items.stream().map(DividendCalendarResponse.Item::stockId).distinct().count(),
                grossByCurrency, taxByCurrency, netByCurrency, pendingNetByCurrency,
                cnyNet.setScale(2, RoundingMode.HALF_UP), cnyPendingNet.setScale(2, RoundingMode.HALF_UP),
                monthlyAverage);

        Map<Long, DividendCalendarResponse.StockRow> byStock = new LinkedHashMap<>();
        for (DividendCalendarResponse.Item item : items) {
            DividendCalendarResponse.StockRow row = byStock.get(item.stockId());
            if (row == null) {
                row = new DividendCalendarResponse.StockRow(item.stockId(), item.code(), item.name(),
                        item.currency(), 0, ZERO, ZERO, ZERO, ZERO);
            }
            BigDecimal pendingNet = item.pending() ? item.net() : ZERO;
            byStock.put(item.stockId(), new DividendCalendarResponse.StockRow(
                    row.stockId(), row.code(), row.name(), row.currency(),
                    row.count() + 1,
                    row.gross().add(item.gross()),
                    row.tax().add(item.tax()),
                    row.net().add(item.net()),
                    row.pendingNet().add(pendingNet)));
        }

        List<DividendCalendarResponse.StockRow> stockRows = new ArrayList<>(byStock.values());
        stockRows.sort(Comparator.comparing(DividendCalendarResponse.StockRow::net).reversed()
                .thenComparing(DividendCalendarResponse.StockRow::code));

        return new DividendCalendarResponse(targetYear, today.toString(), today.getMonthValue(),
                minYear, Math.max(maxYear, targetYear), totals, months, stockRows);
    }

    /** 优先用有效到账日，其次除权日；都无效则视为无法归档 */
    private static LocalDate resolveDate(Dividend d) {
        LocalDate pay = parse(d.payDate());
        if (pay != null) {
            return pay;
        }
        return parse(d.exDate());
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

    private static void add(Map<String, BigDecimal> map, String currency, BigDecimal value) {
        String key = (currency == null || currency.isBlank()) ? CNY : currency.toUpperCase();
        map.merge(key, nullToZero(value), BigDecimal::add);
    }

    private static BigDecimal nullToZero(BigDecimal v) {
        return v == null ? ZERO : v;
    }
}
