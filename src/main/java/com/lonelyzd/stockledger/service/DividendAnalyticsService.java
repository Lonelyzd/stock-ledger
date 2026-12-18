package com.lonelyzd.stockledger.service;

import com.lonelyzd.stockledger.common.ApiException;
import com.lonelyzd.stockledger.domain.Dividend;
import com.lonelyzd.stockledger.domain.DividendGoal;
import com.lonelyzd.stockledger.dto.DividendCoverageResponse;
import com.lonelyzd.stockledger.dto.DividendDashboardResponse;
import com.lonelyzd.stockledger.dto.DividendForecastResponse;
import com.lonelyzd.stockledger.dto.DividendGoalRequest;
import com.lonelyzd.stockledger.dto.HoldingsGroupResponse;
import com.lonelyzd.stockledger.dto.PortfolioResponse;
import com.lonelyzd.stockledger.dto.StockMetrics;
import com.lonelyzd.stockledger.repo.PortfolioRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 分红测算 / 分红覆盖 / 持仓分组三块的聚合计算。
 * 只读，不落库；所有数值都以「人民币口径」做主结论，外币单独列出。
 */
@Service
public class DividendAnalyticsService {

    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final String CNY = "CNY";
    private static final String UNGROUPED = "未分组";
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final PortfolioRepository repo;
    private final PortfolioService portfolioService;

    public DividendAnalyticsService(PortfolioRepository repo, PortfolioService portfolioService) {
        this.repo = repo;
        this.portfolioService = portfolioService;
    }

    // ==================== 年度分红测算 ====================

    public DividendForecastResponse forecast(long userId) {
        return computeForecast(portfolioService.buildPortfolio(userId));
    }

    private DividendForecastResponse computeForecast(PortfolioResponse portfolio) {
        Map<Long, BigDecimal> actualNet = recentNetDividends(portfolio.dividends());

        Map<String, BigDecimal> byCurrency = new TreeMap<>();
        List<DividendForecastResponse.StockForecast> rows = new ArrayList<>();
        BigDecimal cnyAnnual = ZERO;
        BigDecimal cnyMarketValue = ZERO;
        int estimated = 0;

        for (StockMetrics s : portfolio.stocks()) {
            BigDecimal dps;
            String source;
            if (s.dps() != null && s.dps().signum() > 0) {
                dps = s.dps();
                source = "manual";
            } else if (s.quantity() > 0 && actualNet.getOrDefault(s.id(), ZERO).signum() > 0) {
                dps = actualNet.get(s.id()).divide(BigDecimal.valueOf(s.quantity()), 6, RoundingMode.HALF_UP);
                source = "actual";
            } else {
                dps = null;
                source = "none";
            }

            BigDecimal annual = dps == null ? ZERO
                    : dps.multiply(BigDecimal.valueOf(s.quantity())).setScale(2, RoundingMode.HALF_UP);
            BigDecimal marketValue = nullToZero(s.marketValue());
            BigDecimal yieldRate = (marketValue.signum() > 0 && annual.signum() > 0)
                    ? annual.divide(marketValue, 4, RoundingMode.HALF_UP)
                    : null;

            if (annual.signum() > 0) {
                estimated++;
                add(byCurrency, s.currency(), annual);
            }
            /* 分母用全部人民币持仓市值，不能只算有分红的股票，否则股息率会被高估 */
            if (CNY.equalsIgnoreCase(s.currency())) {
                cnyMarketValue = cnyMarketValue.add(marketValue);
                if (annual.signum() > 0) {
                    cnyAnnual = cnyAnnual.add(annual);
                }
            }

            rows.add(new DividendForecastResponse.StockForecast(
                    s.id(), s.code(), s.name(), s.group(), s.currency(), s.quantity(),
                    dps == null ? null : dps.setScale(4, RoundingMode.HALF_UP),
                    source, annual, marketValue, yieldRate));
        }

        BigDecimal portfolioYield = cnyMarketValue.signum() > 0
                ? cnyAnnual.divide(cnyMarketValue, 4, RoundingMode.HALF_UP)
                : null;
        BigDecimal tenYear = null;
        if (portfolioYield != null) {
            double r = portfolioYield.doubleValue();
            tenYear = BigDecimal.valueOf(Math.pow(1 + r, 10)).setScale(1, RoundingMode.HALF_UP);
        }

        rows.sort((a, b) -> b.annualDividend().compareTo(a.annualDividend()));

        return new DividendForecastResponse(
                byCurrency,
                cnyAnnual.setScale(2, RoundingMode.HALF_UP),
                cnyMarketValue.setScale(2, RoundingMode.HALF_UP),
                portfolioYield,
                tenYear,
                cnyAnnual.divide(BigDecimal.valueOf(12), 2, RoundingMode.HALF_UP),
                estimated,
                rows.size(),
                rows);
    }

    /** 近 365 天实收分红净额，按股票汇总（无派息日时用除权日） */
    private Map<Long, BigDecimal> recentNetDividends(List<Dividend> dividends) {
        Map<Long, BigDecimal> result = new HashMap<>();
        LocalDate cutoff = LocalDate.now().minusDays(365);
        for (Dividend d : dividends) {
            String dateText = (d.payDate() != null && !d.payDate().isBlank()) ? d.payDate() : d.exDate();
            LocalDate date = parseDate(dateText);
            if (date != null && date.isBefore(cutoff)) {
                continue;
            }
            BigDecimal gross = nullToZero(d.perShare()).multiply(BigDecimal.valueOf(d.quantity()));
            BigDecimal net = gross.subtract(nullToZero(d.tax()));
            result.merge(d.stockId(), net, BigDecimal::add);
        }
        return result;
    }

    private static LocalDate parseDate(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(text.length() >= 10 ? text.substring(0, 10) : text);
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

    // ==================== 分红覆盖 ====================

    public DividendCoverageResponse coverage(long userId) {
        DividendForecastResponse forecast = computeForecast(portfolioService.buildPortfolio(userId));
        return coverage(forecast.cnyAnnualDividend(), repo.findGoals(userId));
    }

    private DividendCoverageResponse coverage(BigDecimal annual, List<DividendGoal> goals) {
        List<DividendCoverageResponse.GoalCoverage> rows = new ArrayList<>();
        String nextName = null;
        BigDecimal nextGap = ZERO;
        int covered = 0;

        for (DividendGoal g : goals) {
            BigDecimal need = g.monthlyAmount().multiply(BigDecimal.valueOf(12))
                    .setScale(2, RoundingMode.HALF_UP);
            BigDecimal progress = need.signum() > 0
                    ? annual.divide(need, 4, RoundingMode.HALF_UP).min(BigDecimal.ONE)
                    : BigDecimal.ONE;
            boolean hit = annual.compareTo(need) >= 0;
            BigDecimal gap = hit ? ZERO : need.subtract(annual).setScale(2, RoundingMode.HALF_UP);
            if (hit) {
                covered++;
            } else if (nextName == null) {
                nextName = g.name();
                nextGap = gap;
            }
            rows.add(new DividendCoverageResponse.GoalCoverage(
                    g.id(), g.name(), g.monthlyAmount(), need, progress, hit, gap));
        }

        return new DividendCoverageResponse(
                annual,
                annual.divide(BigDecimal.valueOf(12), 2, RoundingMode.HALF_UP),
                covered,
                rows.size(),
                nextName,
                nextGap,
                rows);
    }

    // ==================== 持仓分组 ====================

    public HoldingsGroupResponse groups(long userId) {
        PortfolioResponse portfolio = portfolioService.buildPortfolio(userId);
        return groupsFrom(portfolio, computeForecast(portfolio));
    }

    /** 看板聚合：一次装配完成，避免前端连续请求三次各建一遍持仓 */
    public DividendDashboardResponse dashboard(long userId) {
        PortfolioResponse portfolio = portfolioService.buildPortfolio(userId);
        DividendForecastResponse forecast = computeForecast(portfolio);
        return new DividendDashboardResponse(
                forecast,
                coverage(forecast.cnyAnnualDividend(), repo.findGoals(userId)),
                groupsFrom(portfolio, forecast));
    }

    private HoldingsGroupResponse groupsFrom(PortfolioResponse portfolio, DividendForecastResponse forecast) {
        Map<Long, BigDecimal> annualByStock = new HashMap<>();
        for (DividendForecastResponse.StockForecast f : forecast.stocks()) {
            annualByStock.put(f.id(), f.annualDividend());
        }

        Map<String, GroupAcc> acc = new LinkedHashMap<>();
        List<String> known = new ArrayList<>();
        for (StockMetrics s : portfolio.stocks()) {
            String group = (s.group() == null || s.group().isBlank()) ? UNGROUPED : s.group();
            if (!UNGROUPED.equals(group) && !known.contains(group)) {
                known.add(group);
            }
            GroupAcc a = acc.computeIfAbsent(group, GroupAcc::new);
            a.count++;
            add(a.marketValue, s.currency(), nullToZero(s.marketValue()));
            add(a.costAmount, s.currency(), nullToZero(s.costAmount()));
            add(a.totalPnl, s.currency(), nullToZero(s.totalPnl()));
            add(a.annualDividend, s.currency(), annualByStock.getOrDefault(s.id(), ZERO));
        }

        List<HoldingsGroupResponse.GroupSummary> groups = new ArrayList<>();
        acc.forEach((name, a) -> {
            if (!UNGROUPED.equals(name)) {
                groups.add(a.toSummary());
            }
        });
        GroupAcc tail = acc.get(UNGROUPED);
        if (tail != null) {
            groups.add(tail.toSummary());
        }
        return new HoldingsGroupResponse(groups, known, UNGROUPED);
    }

    private static final class GroupAcc {
        private final String name;
        private int count;
        private final Map<String, BigDecimal> marketValue = new TreeMap<>();
        private final Map<String, BigDecimal> costAmount = new TreeMap<>();
        private final Map<String, BigDecimal> totalPnl = new TreeMap<>();
        private final Map<String, BigDecimal> annualDividend = new TreeMap<>();

        private GroupAcc(String name) {
            this.name = name;
        }

        private HoldingsGroupResponse.GroupSummary toSummary() {
            return new HoldingsGroupResponse.GroupSummary(name, count, marketValue, costAmount,
                    totalPnl, annualDividend);
        }
    }

    // ==================== 覆盖目标的维护 ====================

    @Transactional
    public long createGoal(long userId, DividendGoalRequest req) {
        String name = req.name().trim();
        ensureNameFree(userId, name, null);
        int sort = repo.findGoals(userId).stream().mapToInt(DividendGoal::sortOrder).max().orElse(0) + 1;
        return repo.insertGoal(userId, name, req.monthlyAmount().setScale(2, RoundingMode.HALF_UP),
                sort, LocalDateTime.now().format(DATE_TIME));
    }

    @Transactional
    public void updateGoal(long userId, long id, DividendGoalRequest req) {
        String name = req.name().trim();
        ensureNameFree(userId, name, id);
        if (repo.updateGoal(userId, id, name, req.monthlyAmount().setScale(2, RoundingMode.HALF_UP)) == 0) {
            throw new ApiException(404, "覆盖目标不存在");
        }
    }

    @Transactional
    public void deleteGoal(long userId, long id) {
        if (repo.deleteGoal(userId, id) == 0) {
            throw new ApiException(404, "覆盖目标不存在");
        }
    }

    private void ensureNameFree(long userId, String name, Long selfId) {
        boolean dup = repo.findGoals(userId).stream()
                .anyMatch(g -> g.name().equals(name) && (selfId == null || !selfId.equals(g.id())));
        if (dup) {
            throw new ApiException(400, "已存在同名目标：" + name);
        }
    }

    // ==================== 工具 ====================

    private static void add(Map<String, BigDecimal> map, String currency, BigDecimal value) {
        if (value == null || value.signum() == 0) {
            return;
        }
        String key = (currency == null || currency.isBlank()) ? CNY : currency;
        map.merge(key, value, BigDecimal::add);
    }

    private static BigDecimal nullToZero(BigDecimal v) {
        return v == null ? ZERO : v;
    }

}
