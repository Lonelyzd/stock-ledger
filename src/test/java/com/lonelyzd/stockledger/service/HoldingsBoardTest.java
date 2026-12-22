package com.lonelyzd.stockledger.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lonelyzd.stockledger.common.ApiException;
import com.lonelyzd.stockledger.dto.DividendDashboardResponse;
import com.lonelyzd.stockledger.dto.DividendForecastResponse;
import com.lonelyzd.stockledger.dto.DividendTargetResponse;
import com.lonelyzd.stockledger.dto.HoldingsMarketResponse;
import com.lonelyzd.stockledger.dto.PortfolioResponse;
import com.lonelyzd.stockledger.dto.StockMetrics;
import com.lonelyzd.stockledger.repo.PortfolioRepository;
import com.lonelyzd.stockledger.repo.UserPrefsRepository;
import com.lonelyzd.stockledger.repo.UserSettingsRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.sqlite.SQLiteDataSource;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 持有页收息概览的集成测试：真实 SQLite 内存库 + 真实 SQL。
 * 覆盖止盈止损计算与设置、年度收息目标进度、12 个月收息聚合与市场分布。
 */
class HoldingsBoardTest {

    private static final String CREATED_AT = "2026-01-01 00:00:00";

    private JdbcTemplate jdbc;
    private PortfolioRepository repo;
    private UserPrefsRepository prefs;
    private PortfolioService portfolioService;
    private DividendAnalyticsService analytics;
    private long userId;
    private long stockId;

    @BeforeEach
    void setUp() throws Exception {
        SQLiteDataSource sqlite = new SQLiteDataSource();
        sqlite.setUrl("jdbc:sqlite::memory:");
        Connection conn = sqlite.getConnection();
        try (Statement st = conn.createStatement()) {
            st.execute("PRAGMA foreign_keys = ON");
        }
        ScriptUtils.executeSqlScript(conn, new ClassPathResource("schema.sql"));
        this.jdbc = new JdbcTemplate(new SingleConnectionDataSource(conn, true));
        this.repo = new PortfolioRepository(jdbc);
        this.prefs = new UserPrefsRepository(jdbc);
        FeeSettingsService feeSettings = new FeeSettingsService(jdbc, new UserSettingsRepository(jdbc));
        this.portfolioService = new PortfolioService(repo, new QuoteService(new ObjectMapper()), feeSettings, prefs);
        this.analytics = new DividendAnalyticsService(repo, portfolioService, prefs);

        this.userId = insertUser("alice");
        this.stockId = repo.insertStock(userId, "600519", "贵州茅台", "A股", "CNY",
                new BigDecimal("10.00"), "2026-01-01", null, null, null,
                new BigDecimal("1.00"), CREATED_AT, null, null);
    }

    private long insertUser(String name) {
        Long id = jdbc.queryForObject(
                "INSERT INTO users (username, password_hash, created_at) VALUES (?, ?, ?) RETURNING id",
                Long.class, name, "hash", CREATED_AT);
        return id == null ? 0L : id;
    }

    private long addStock(String code, String name, String market, String currency,
                          String price, String dps) {
        return repo.insertStock(userId, code, name, market, currency,
                price == null ? null : new BigDecimal(price), price == null ? null : "2026-01-01",
                null, null, null, dps == null ? null : new BigDecimal(dps), CREATED_AT, null, null);
    }

    private void buy(long stockId, String price, long quantity) {
        repo.insertTrade(stockId, "2026-01-05", "buy", new BigDecimal(price), quantity,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null, CREATED_AT);
    }

    private void sell(long stockId, String price, long quantity) {
        repo.insertTrade(stockId, "2026-02-05", "sell", new BigDecimal(price), quantity,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null, CREATED_AT);
    }

    private StockMetrics metrics(long stockId) {
        PortfolioResponse response = portfolioService.buildPortfolio(userId);
        return response.stocks().stream().filter(m -> m.id() == stockId).findFirst()
                .orElseThrow(() -> new AssertionError("未找到目标股票指标"));
    }

    // ==================== 止盈止损 ====================

    @Test
    @DisplayName("止盈止损：按现价计算距离并判定是否触及")
    void stopTargetsDistanceAndHit() {
        buy(stockId, "10.00", 1000);
        portfolioService.updateStockTargets(userId, stockId, new BigDecimal("12"), new BigDecimal("8"));

        StockMetrics m = metrics(stockId);
        assertEquals(0, new BigDecimal("12.00").compareTo(m.stopProfitPrice()));
        assertEquals(0, new BigDecimal("8.00").compareTo(m.stopLossPrice()));
        assertEquals(0, new BigDecimal("0.2").compareTo(m.stopProfitDistance()));
        assertEquals(0, new BigDecimal("-0.2").compareTo(m.stopLossDistance()));
        assertFalse(m.stopProfitHit());
        assertFalse(m.stopLossHit());

        /* 现价涨到 12 → 止盈触及；跌到 8 → 止损触及 */
        repo.updateStockPrice(userId, stockId, new BigDecimal("12.00"), "2026-06-01");
        StockMetrics hitProfit = metrics(stockId);
        assertTrue(hitProfit.stopProfitHit());
        assertFalse(hitProfit.stopLossHit());
        assertEquals(0, BigDecimal.ZERO.compareTo(hitProfit.stopProfitDistance()));

        repo.updateStockPrice(userId, stockId, new BigDecimal("8.00"), "2026-06-01");
        StockMetrics hitLoss = metrics(stockId);
        assertFalse(hitLoss.stopProfitHit());
        assertTrue(hitLoss.stopLossHit());
        assertEquals(0, BigDecimal.ZERO.compareTo(hitLoss.stopLossDistance()));
    }

    @Test
    @DisplayName("止盈止损：设置 0 视为清除，负数拒绝；清仓后不再计算距离与触及")
    void stopTargetsNormalizeAndClosedPosition() {
        buy(stockId, "10.00", 1000);
        portfolioService.updateStockTargets(userId, stockId, new BigDecimal("12"), new BigDecimal("8"));
        portfolioService.updateStockTargets(userId, stockId, BigDecimal.ZERO, null);

        StockMetrics cleared = metrics(stockId);
        assertNull(cleared.stopProfitPrice());
        assertNull(cleared.stopLossPrice());
        assertNull(cleared.stopProfitDistance());
        assertNull(cleared.stopLossDistance());
        assertFalse(cleared.stopProfitHit());
        assertFalse(cleared.stopLossHit());

        ApiException ex = assertThrows(ApiException.class,
                () -> portfolioService.updateStockTargets(userId, stockId, new BigDecimal("-1"), null));
        assertEquals(400, ex.getStatus());

        portfolioService.updateStockTargets(userId, stockId, new BigDecimal("12"), new BigDecimal("8"));
        sell(stockId, "10.00", 1000);
        StockMetrics closed = metrics(stockId);
        assertFalse(closed.hasOpenPosition());
        assertNull(closed.stopProfitDistance());
        assertNull(closed.stopLossDistance());
        assertFalse(closed.stopProfitHit());
        assertFalse(closed.stopLossHit());
    }

    @Test
    @DisplayName("止盈止损：修改别人的股票返回 404，不越权写入")
    void stopTargetsAccountIsolation() {
        long bobId = insertUser("bob");
        buy(stockId, "10.00", 1000);

        ApiException ex = assertThrows(ApiException.class,
                () -> portfolioService.updateStockTargets(bobId, stockId, new BigDecimal("12"), null));
        assertEquals(404, ex.getStatus());
        assertNull(metrics(stockId).stopProfitPrice());
    }

    // ==================== 年度收息目标 ====================

    @Test
    @DisplayName("年度目标未设置时只返回测算，不推算缺口与所需本金")
    void targetUnset() {
        buy(stockId, "10.00", 1000);
        DividendTargetResponse t = analytics.dashboard(userId).target();

        assertNull(t.annualTarget());
        assertEquals(0, new BigDecimal("1000.00").compareTo(t.estimatedAnnual()));
        assertFalse(t.achieved());
        assertNull(t.gap());
        assertNull(t.progress());
        assertNull(t.requiredPrincipal());
        assertNull(t.targetMonthly());
        assertEquals(0, new BigDecimal("0.1").compareTo(t.portfolioYield()));
    }

    @Test
    @DisplayName("年度目标未达成：缺口、达成率与按组合股息率推算的所需本金")
    void targetProgressAndRequiredPrincipal() {
        buy(stockId, "10.00", 1000);
        /* 预计全年分红 1.00 × 1000 = 1000，市值 10000，组合息率 0.1（10%） */
        jdbc.update("INSERT INTO user_prefs (user_id, cost_basis, annual_dividend_target, updated_at) "
                + "VALUES (?, 'average', ?, ?) ON CONFLICT(user_id) DO UPDATE SET annual_dividend_target = excluded.annual_dividend_target",
                userId, new BigDecimal("2000"), CREATED_AT);

        DividendTargetResponse t = analytics.dashboard(userId).target();

        assertEquals(0, new BigDecimal("2000.00").compareTo(t.annualTarget()));
        assertEquals(0, new BigDecimal("1000.00").compareTo(t.estimatedAnnual()));
        assertEquals(0, new BigDecimal("1000.00").compareTo(t.gap()));
        assertEquals(0, new BigDecimal("0.5").compareTo(t.progress()));
        assertFalse(t.achieved());
        /* 缺口 1000 ÷ 息率 0.1 = 10000 */
        assertEquals(0, new BigDecimal("10000.00").compareTo(t.requiredPrincipal()));
        assertEquals(0, new BigDecimal("166.67").compareTo(t.targetMonthly()));
    }

    @Test
    @DisplayName("年度目标已达成：缺口为 0，不再给出所需本金")
    void targetAchieved() {
        buy(stockId, "10.00", 1000);
        /* 预计全年 1000，目标 800 → 已达成 */
        jdbc.update("INSERT INTO user_prefs (user_id, cost_basis, annual_dividend_target, updated_at) "
                + "VALUES (?, 'average', ?, ?) ON CONFLICT(user_id) DO UPDATE SET annual_dividend_target = excluded.annual_dividend_target",
                userId, new BigDecimal("800"), CREATED_AT);

        DividendTargetResponse t = analytics.dashboard(userId).target();

        assertTrue(t.achieved());
        assertEquals(0, BigDecimal.ZERO.compareTo(t.gap()));
        assertNull(t.requiredPrincipal());
        assertEquals(0, new BigDecimal("1.25").compareTo(t.progress()));
    }

    @Test
    @DisplayName("年度目标保存在 user_prefs，不覆盖成本口径；0 与空都视为未设置")
    void annualTargetPersistsAlongsideCostBasis() {
        prefs.saveCostBasis(userId, com.lonelyzd.stockledger.domain.CostBasis.DILUTED, CREATED_AT);
        prefs.saveAnnualDividendTarget(userId, new BigDecimal("60000.00"), CREATED_AT);

        assertEquals(0, new BigDecimal("60000").compareTo(prefs.annualDividendTarget(userId)));
        assertEquals(com.lonelyzd.stockledger.domain.CostBasis.DILUTED, prefs.costBasis(userId));

        prefs.saveAnnualDividendTarget(userId, null, CREATED_AT);
        assertNull(prefs.annualDividendTarget(userId));
        assertEquals(com.lonelyzd.stockledger.domain.CostBasis.DILUTED, prefs.costBasis(userId));
    }

    // ==================== 12 个月收息 ====================

    @Test
    @DisplayName("12 个月收息：按到账日归月，过去为已到账、未来为待发放，外币与非本年跳过")
    void monthlyDividendsAggregation() {
        buy(stockId, "10.00", 1000);
        int year = LocalDate.now().getYear();
        LocalDate today = LocalDate.now();

        /* 本年 1 月 10 日已到账：1000 × (1.0 - 0.1 税) = 900 */
        repo.insertDividend(stockId, year + "-01-02", year + "-01-10",
                new BigDecimal("1.00"), 1000, new BigDecimal("100"), null, CREATED_AT);
        /* 除权日在上年 12 月、到账日在本年 2 月：按到账日归入 2 月，而不是归入上年 */
        LocalDate febPay = LocalDate.of(year, 2, 10);
        String febPayText = febPay.toString();
        repo.insertDividend(stockId, (year - 1) + "-12-25", febPayText,
                new BigDecimal("0.40"), 1000, BigDecimal.ZERO, null, CREATED_AT);
        /* 上一年的分红不进本年柱状图 */
        repo.insertDividend(stockId, (year - 1) + "-06-01", (year - 1) + "-06-15",
                new BigDecimal("1.00"), 1000, BigDecimal.ZERO, null, CREATED_AT);
        /* 外币分红不计入人民币柱状图 */
        long hk = addStock("00700", "腾讯控股", "港股", "HKD", "300", "10.0");
        buy(hk, "300", 100);
        repo.insertDividend(hk, year + "-03-01", year + "-03-20",
                new BigDecimal("3.00"), 100, BigDecimal.ZERO, null, CREATED_AT);

        LocalDate future = LocalDate.of(year, 12, 31);
        repo.insertDividend(stockId, year + "-12-20", future.toString(),
                new BigDecimal("2.00"), 1000, new BigDecimal("50"), null, CREATED_AT);

        DividendDashboardResponse board = analytics.dashboard(userId);
        List<DividendDashboardResponse.MonthlyDividend> months = board.monthlyDividends();

        assertEquals(12, months.size());
        assertEquals(1, months.get(0).month());
        assertEquals("1月", months.get(0).label());

        /* 到账日已过 → 计入已到账，否则计入待发放（跨年运行也稳定） */
        assertMonth(months.get(0), LocalDate.of(year, 1, 10), today, "900.00");
        assertMonth(months.get(1), febPay, today, "400.00");

        /* 3 月只有港股分红 → 人民币口径为 0 */
        assertEquals(0, months.get(2).count());

        assertMonth(months.get(11), future, today, "1950.00");

        /* 年度目标里的「本年已到账」等于 12 个月已到账之和 */
        BigDecimal receivedSum = months.stream()
                .map(DividendDashboardResponse.MonthlyDividend::receivedNet)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        assertEquals(0, receivedSum.compareTo(board.target().receivedThisYear()));
    }

    /* 断言某月的到账口径：到账日已过为已到账，否则为待发放，合计金额固定 */
    private static void assertMonth(DividendDashboardResponse.MonthlyDividend m,
                                    LocalDate payDate, LocalDate today, String total) {
        BigDecimal expected = new BigDecimal(total);
        if (payDate.isAfter(today)) {
            assertEquals(0, BigDecimal.ZERO.compareTo(m.receivedNet()));
            assertEquals(0, expected.compareTo(m.pendingNet()));
            assertEquals(1, m.count());
            assertEquals(1, m.pendingCount());
        } else {
            assertEquals(0, expected.compareTo(m.receivedNet()));
            assertEquals(0, BigDecimal.ZERO.compareTo(m.pendingNet()));
            assertEquals(1, m.count());
            assertEquals(0, m.pendingCount());
        }
    }

    // ==================== 市场分布 ====================

    @Test
    @DisplayName("市场分布：按 market 归并，未填市场的归入「未分类」并排在最后")
    void marketsGrouping() {
        buy(stockId, "10.00", 1000);
        long hk = addStock("00700", "腾讯控股", "港股", "HKD", "300", "10.0");
        buy(hk, "300", 100);
        long noMarket = addStock("000001", "无市场股票", "", "CNY", "5", "0.5");
        buy(noMarket, "5", 200);

        HoldingsMarketResponse markets = analytics.dashboard(userId).markets();
        List<HoldingsMarketResponse.MarketSummary> list = markets.markets();

        assertEquals(3, list.size());
        assertEquals("A股", list.get(0).market());
        assertEquals(1, list.get(0).stockCount());
        assertEquals(0, new BigDecimal("10000.00").compareTo(list.get(0).marketValue().get("CNY")));
        assertEquals(0, new BigDecimal("1000.00").compareTo(list.get(0).annualDividend().get("CNY")));

        assertEquals("港股", list.get(1).market());
        assertEquals(1, list.get(1).stockCount());
        assertEquals(0, new BigDecimal("30000.00").compareTo(list.get(1).marketValue().get("HKD")));
        assertEquals(0, new BigDecimal("1000.00").compareTo(list.get(1).annualDividend().get("HKD")));

        assertEquals("未分类", list.get(2).market());
        assertEquals(1, list.get(2).stockCount());
        assertEquals(0, new BigDecimal("1000.00").compareTo(list.get(2).marketValue().get("CNY")));
        assertEquals("未分类", markets.unclassifiedLabel());
        assertEquals(List.of("A股", "港股"), markets.knownMarkets());
    }

    @Test
    @DisplayName("看板聚合一次返回：测算、覆盖、分组、市场、目标、12 个月收息")
    void dashboardAggregatesAllSections() {
        buy(stockId, "10.00", 1000);
        DividendDashboardResponse board = analytics.dashboard(userId);

        assertNotNull(board.forecast());
        assertNotNull(board.coverage());
        assertNotNull(board.groups());
        assertNotNull(board.markets());
        assertNotNull(board.target());
        assertEquals(12, board.monthlyDividends().size());
        DividendForecastResponse forecast = board.forecast();
        assertEquals(0, new BigDecimal("1000.00").compareTo(forecast.cnyAnnualDividend()));
    }
}
