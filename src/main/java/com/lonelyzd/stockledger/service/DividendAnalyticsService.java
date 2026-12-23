package com.lonelyzd.stockledger.service;

import com.lonelyzd.stockledger.common.ApiException;
import com.lonelyzd.stockledger.domain.Dividend;
import com.lonelyzd.stockledger.domain.DividendGoal;
import com.lonelyzd.stockledger.dto.DividendCoverageResponse;
import com.lonelyzd.stockledger.dto.DividendDashboardResponse;
import com.lonelyzd.stockledger.dto.DividendForecastResponse;
import com.lonelyzd.stockledger.dto.DividendGoalRequest;
import com.lonelyzd.stockledger.dto.DividendTargetResponse;
import com.lonelyzd.stockledger.dto.HoldingsGroupResponse;
import com.lonelyzd.stockledger.dto.HoldingsMarketResponse;
import com.lonelyzd.stockledger.dto.PortfolioResponse;
import com.lonelyzd.stockledger.dto.StockMetrics;
import com.lonelyzd.stockledger.repo.PortfolioRepository;
import com.lonelyzd.stockledger.repo.UserPrefsRepository;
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
    private static final String UNCLASSIFIED = "未分类";
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final PortfolioRepository repo;
    private final PortfolioService portfolioService;
    private final UserPrefsRepository userPrefs;

    public DividendAnalyticsService(PortfolioRepository repo, PortfolioService portfolioService,
                                    UserPrefsRepository userPrefs) {
        this.repo = repo;
        this.portfolioService = portfolioService;
        this.userPrefs = userPrefs;
    }

    // ==================== 年度分红测算 ====================

    public DividendForecastResponse forecast(long userId) {
        return computeForecast(portfolioService.buildPortfolio(userId));
    }

    private DividendForecastResponse computeForecast(PortfolioResponse portfolio) {
        return computeForecast(portfolio, LocalDate.now());
    }

    private DividendForecastResponse computeForecast(PortfolioResponse portfolio, LocalDate today) {
        Map<Long, BigDecimal> actualNet = recentNetDividends(portfolio.dividends(), today);

        Map<String, BigDecimal> byCurrency = new TreeMap<>();
        List<DividendForecastResponse.StockForecast> rows = new ArrayList<>();
        BigDecimal cnyAnnual = ZERO;
        BigDecimal cnyMarketValue = ZERO;
        int estimated = 0;

        for (StockMetrics s : portfolio.stocks()) {
            /* 已清仓股票不再产生未来分红，不进入测算明细与「只持仓」计数 */
            if (!s.hasOpenPosition()) {
                continue;
            }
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
    private Map<Long, BigDecimal> recentNetDividends(List<Dividend> dividends, LocalDate today) {
        Map<Long, BigDecimal> result = new HashMap<>();
        LocalDate cutoff = today.minusDays(365);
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
        List<DividendDashboardResponse.MonthlyDividend> monthly = monthlyDividends(portfolio);
        BigDecimal received = monthly.stream()
                .map(DividendDashboardResponse.MonthlyDividend::receivedNet)
                .reduce(ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        DividendTargetResponse target = target(userId, forecast, received);
        return new DividendDashboardResponse(
                forecast,
                coverage(forecast.cnyAnnualDividend(), repo.findGoals(userId)),
                groupsFrom(portfolio, forecast),
                marketsFrom(portfolio, forecast),
                target,
                monthly);
    }

    /** 当前自然年 12 个月的人民币收息汇总（已到账 / 待发放分开），供持有页柱状图与「本年到账」使用 */
    private List<DividendDashboardResponse.MonthlyDividend> monthlyDividends(PortfolioResponse portfolio) {
        LocalDate today = LocalDate.now();
        int year = today.getYear();
        Map<Long, String> currencyByStock = new HashMap<>();
        for (StockMetrics s : portfolio.stocks()) {
            currencyByStock.put(s.id(), s.currency());
        }
        BigDecimal[] received = new BigDecimal[13];
        BigDecimal[] pending = new BigDecimal[13];
        int[] count = new int[13];
        int[] pendingCount = new int[13];
        for (int i = 1; i <= 12; i++) {
            received[i] = ZERO;
            pending[i] = ZERO;
        }
        for (Dividend d : portfolio.dividends()) {
            if (!CNY.equalsIgnoreCase(currencyByStock.getOrDefault(d.stockId(), CNY))) {
                continue;
            }
            String dateText = (d.payDate() != null && !d.payDate().isBlank()) ? d.payDate() : d.exDate();
            LocalDate date = parseDate(dateText);
            if (date == null || date.getYear() != year) {
                continue;
            }
            int m = date.getMonthValue();
            BigDecimal gross = nullToZero(d.perShare()).multiply(BigDecimal.valueOf(d.quantity()));
            BigDecimal net = gross.subtract(nullToZero(d.tax()));
            count[m]++;
            if (date.isAfter(today)) {
                pending[m] = pending[m].add(net);
                pendingCount[m]++;
            } else {
                received[m] = received[m].add(net);
            }
        }
        List<DividendDashboardResponse.MonthlyDividend> months = new ArrayList<>();
        for (int m = 1; m <= 12; m++) {
            months.add(new DividendDashboardResponse.MonthlyDividend(
                    m, m + "月",
                    received[m].setScale(2, RoundingMode.HALF_UP),
                    pending[m].setScale(2, RoundingMode.HALF_UP),
                    count[m], pendingCount[m]));
        }
        return months;
    }

    /** 年度收息目标进度：预计全年 vs 目标，缺口、达成率、按组合股息率推算还需本金 */
    private DividendTargetResponse target(long userId, DividendForecastResponse forecast, BigDecimal receivedThisYear) {
        BigDecimal estimated = forecast.cnyAnnualDividend();
        BigDecimal target = userPrefs.annualDividendTarget(userId);
        if (target != null && target.signum() <= 0) {
            target = null;
        }
        BigDecimal remaining = estimated.subtract(receivedThisYear);
        if (remaining.signum() < 0) {
            remaining = ZERO;
        }
        if (target == null) {
            return new DividendTargetResponse(null, estimated, receivedThisYear,
                    remaining.setScale(2, RoundingMode.HALF_UP), null, null, null, false, null,
                    forecast.portfolioYield());
        }
        BigDecimal gapRaw = target.subtract(estimated);
        boolean achieved = gapRaw.signum() <= 0;
        BigDecimal gap = achieved ? ZERO : gapRaw.setScale(2, RoundingMode.HALF_UP);
        BigDecimal progress = estimated.divide(target, 4, RoundingMode.HALF_UP);
        BigDecimal yield = forecast.portfolioYield();
        BigDecimal requiredPrincipal = null;
        if (!achieved && yield != null && yield.signum() > 0) {
            requiredPrincipal = gap.divide(yield, 2, RoundingMode.HALF_UP);
        }
        return new DividendTargetResponse(
                target.setScale(2, RoundingMode.HALF_UP),
                estimated,
                receivedThisYear,
                remaining.setScale(2, RoundingMode.HALF_UP),
                target.divide(BigDecimal.valueOf(12), 2, RoundingMode.HALF_UP),
                gap,
                progress,
                achieved,
                requiredPrincipal,
                yield);
    }

    private HoldingsMarketResponse marketsFrom(PortfolioResponse portfolio, DividendForecastResponse forecast) {
        Map<Long, BigDecimal> annualByStock = new HashMap<>();
        for (DividendForecastResponse.StockForecast f : forecast.stocks()) {
            annualByStock.put(f.id(), f.annualDividend());
        }
        Map<String, MarketAcc> acc = new LinkedHashMap<>();
        List<String> known = new ArrayList<>();
        for (StockMetrics s : portfolio.stocks()) {
            String market = (s.market() == null || s.market().isBlank()) ? UNCLASSIFIED : s.market().trim();
            /* 已用过的市场名保留为筛选候选，即使该市场只剩已清仓股票 */
            if (!UNCLASSIFIED.equals(market) && !known.contains(market)) {
                known.add(market);
            }
            /* 已清仓股票不计入持仓市场分布（市值 / 成本已为 0，也不应再算「只数」） */
            if (!s.hasOpenPosition()) {
                continue;
            }
            MarketAcc a = acc.computeIfAbsent(market, MarketAcc::new);
            a.count++;
            add(a.marketValue, s.currency(), nullToZero(s.marketValue()));
            add(a.costAmount, s.currency(), nullToZero(s.costAmount()));
            add(a.totalPnl, s.currency(), nullToZero(s.totalPnl()));
            add(a.annualDividend, s.currency(), annualByStock.getOrDefault(s.id(), ZERO));
        }
        List<HoldingsMarketResponse.MarketSummary> markets = new ArrayList<>();
        acc.forEach((name, a) -> {
            if (!UNCLASSIFIED.equals(name)) {
                markets.add(a.toSummary());
            }
        });
        MarketAcc tail = acc.get(UNCLASSIFIED);
        if (tail != null) {
            markets.add(tail.toSummary());
        }
        return new HoldingsMarketResponse(markets, known, UNCLASSIFIED);
    }

    private static final class MarketAcc {
        private final String market;
        private int count;
        private final Map<String, BigDecimal> marketValue = new TreeMap<>();
        private final Map<String, BigDecimal> costAmount = new TreeMap<>();
        private final Map<String, BigDecimal> totalPnl = new TreeMap<>();
        private final Map<String, BigDecimal> annualDividend = new TreeMap<>();

        private MarketAcc(String market) {
            this.market = market;
        }

        private HoldingsMarketResponse.MarketSummary toSummary() {
            return new HoldingsMarketResponse.MarketSummary(market, count, marketValue, costAmount,
                    totalPnl, annualDividend);
        }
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
            /* 已清仓股票不计入持仓分组统计（市值 / 成本已为 0，也不应再算「只数」） */
            if (!s.hasOpenPosition()) {
                continue;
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
