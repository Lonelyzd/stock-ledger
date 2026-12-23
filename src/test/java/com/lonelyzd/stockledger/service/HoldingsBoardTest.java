package com.lonelyzd.stockledger.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lonelyzd.stockledger.common.ApiException;
import com.lonelyzd.stockledger.dto.DividendDashboardResponse;
import com.lonelyzd.stockledger.dto.DividendForecastResponse;
import com.lonelyzd.stockledger.dto.DividendTargetResponse;
import com.lonelyzd.stockledger.dto.HoldingsGroupResponse;
import com.lonelyzd.stockledger.dto.HoldingsMarketResponse;
import com.lonelyzd.stockledger.dto.ImportPayload;
import com.lonelyzd.stockledger.dto.ImportResult;
import com.lonelyzd.stockledger.dto.PortfolioResponse;
import com.lonelyzd.stockledger.dto.StockMetrics;
import com.lonelyzd.stockledger.domain.Stock;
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

    @Test
    @DisplayName("止盈止损比例：按分红摊薄成本 × 比例换算生效目标价，并照常计算距离与触及")
    void stopRatioResolvesFromDilutedDividendCost() {
        buy(stockId, "10.00", 1000);
        portfolioService.updateStockTargets(userId, stockId, null, null,
                new BigDecimal("1.025"), new BigDecimal("0.92"));

        StockMetrics m = metrics(stockId);
        assertEquals(0, new BigDecimal("10.0000").compareTo(m.dilutedDividendCost()));
        assertEquals(0, new BigDecimal("1.025").compareTo(m.stopProfitRatio()));
        assertEquals(0, new BigDecimal("0.92").compareTo(m.stopLossRatio()));
        /* 10 × 1.025 = 10.25，10 × 0.92 = 9.2 */
        assertEquals(0, new BigDecimal("10.2500").compareTo(m.stopProfitPrice()));
        assertEquals(0, new BigDecimal("9.2000").compareTo(m.stopLossPrice()));
        assertEquals(0, new BigDecimal("0.025000").compareTo(m.stopProfitDistance()));
        assertEquals(0, new BigDecimal("-0.080000").compareTo(m.stopLossDistance()));
        assertFalse(m.stopProfitHit());
        assertFalse(m.stopLossHit());

        /* 现价 10.25 → 触及止盈；9.2 → 触及止损 */
        repo.updateStockPrice(userId, stockId, new BigDecimal("10.25"), "2026-06-01");
        StockMetrics profitHit = metrics(stockId);
        assertTrue(profitHit.stopProfitHit());
        assertEquals(0, BigDecimal.ZERO.compareTo(profitHit.stopProfitDistance()));

        repo.updateStockPrice(userId, stockId, new BigDecimal("9.20"), "2026-06-01");
        StockMetrics lossHit = metrics(stockId);
        assertFalse(lossHit.stopProfitHit());
        assertTrue(lossHit.stopLossHit());
        assertEquals(0, BigDecimal.ZERO.compareTo(lossHit.stopLossDistance()));
    }

    @Test
    @DisplayName("止盈止损比例：分红摊薄成本随分红与卖出净收入下降，且不受成本口径偏好影响")
    void stopRatioFollowsDividendDilution() {
        buy(stockId, "10.00", 1000);
        portfolioService.updateStockTargets(userId, stockId, null, null,
                new BigDecimal("1.025"), new BigDecimal("0.92"));
        /* 每股分红 1 元、1000 股、税 0 → 摊薄成本 (10000 − 1000) ÷ 1000 = 9 */
        repo.insertDividend(stockId, "2026-03-01", "2026-03-10",
                new BigDecimal("1.00"), 1000, BigDecimal.ZERO, null, CREATED_AT);

        StockMetrics diluted = metrics(stockId);
        assertEquals(0, new BigDecimal("9.0000").compareTo(diluted.dilutedDividendCost()));
        assertEquals(0, new BigDecimal("9.2250").compareTo(diluted.stopProfitPrice()));
        assertEquals(0, new BigDecimal("8.2800").compareTo(diluted.stopLossPrice()));

        /* 切换成加权平均口径，比例换算依据仍是分红摊薄成本，结果不变 */
        prefs.saveCostBasis(userId, com.lonelyzd.stockledger.domain.CostBasis.AVERAGE, CREATED_AT);
        StockMetrics average = metrics(stockId);
        assertEquals(0, new BigDecimal("9.0000").compareTo(average.dilutedDividendCost()));
        assertEquals(0, new BigDecimal("9.2250").compareTo(average.stopProfitPrice()));
    }

    @Test
    @DisplayName("止盈止损比例：同侧固定价与比例二选一（比例优先并清空固定价），0 或旧重载清除；负数 400")
    void stopRatioNormalizeSwitchAndClear() {
        buy(stockId, "10.00", 1000);

        /* 同侧同时给固定价与比例 → 比例生效并清空固定价 */
        portfolioService.updateStockTargets(userId, stockId, new BigDecimal("12"), new BigDecimal("8"),
                new BigDecimal("1.025"), null);
        StockMetrics ratioWins = metrics(stockId);
        assertEquals(0, new BigDecimal("10.2500").compareTo(ratioWins.stopProfitPrice()));
        assertEquals(0, new BigDecimal("1.025").compareTo(ratioWins.stopProfitRatio()));
        assertEquals(0, new BigDecimal("8.00").compareTo(ratioWins.stopLossPrice()));
        assertNull(ratioWins.stopLossRatio());
        assertNull(repo.findStock(userId, stockId).orElseThrow().stopProfitPrice());

        /* 切回固定价：比例传 0 清除，固定价照常写入 */
        portfolioService.updateStockTargets(userId, stockId, new BigDecimal("12"), null,
                BigDecimal.ZERO, null);
        StockMetrics backToPrice = metrics(stockId);
        assertEquals(0, new BigDecimal("12.00").compareTo(backToPrice.stopProfitPrice()));
        assertNull(backToPrice.stopProfitRatio());
        assertNull(backToPrice.stopLossPrice());
        assertNull(backToPrice.stopLossRatio());

        ApiException profitEx = assertThrows(ApiException.class,
                () -> portfolioService.updateStockTargets(userId, stockId, null, null,
                        new BigDecimal("-0.1"), null));
        assertEquals(400, profitEx.getStatus());
        assertEquals("止盈比例不能为负", profitEx.getMessage());

        ApiException lossEx = assertThrows(ApiException.class,
                () -> portfolioService.updateStockTargets(userId, stockId, null, null,
                        null, new BigDecimal("-0.1")));
        assertEquals(400, lossEx.getStatus());
        assertEquals("止损比例不能为负", lossEx.getMessage());

        /* 旧 4 参入口只写固定价，比例被清空 */
        portfolioService.updateStockTargets(userId, stockId, null, null,
                new BigDecimal("1.025"), new BigDecimal("0.92"));
        portfolioService.updateStockTargets(userId, stockId, new BigDecimal("11"), new BigDecimal("9"));
        StockMetrics legacy = metrics(stockId);
        assertNull(legacy.stopProfitRatio());
        assertNull(legacy.stopLossRatio());
        assertEquals(0, new BigDecimal("11.00").compareTo(legacy.stopProfitPrice()));
        assertEquals(0, new BigDecimal("9.00").compareTo(legacy.stopLossPrice()));
    }

    @Test
    @DisplayName("止盈止损比例：清仓后比例保留但无成本可换算，生效价 / 距离为空且不触及")
    void stopRatioClosedPositionKeepsRatioOnly() {
        buy(stockId, "10.00", 1000);
        portfolioService.updateStockTargets(userId, stockId, null, null,
                new BigDecimal("1.025"), new BigDecimal("0.92"));
        sell(stockId, "10.00", 1000);

        StockMetrics closed = metrics(stockId);
        assertFalse(closed.hasOpenPosition());
        assertNull(closed.dilutedDividendCost());
        assertNull(closed.stopProfitPrice());
        assertNull(closed.stopLossPrice());
        assertNull(closed.stopProfitDistance());
        assertNull(closed.stopLossDistance());
        assertFalse(closed.stopProfitHit());
        assertFalse(closed.stopLossHit());
        assertEquals(0, new BigDecimal("1.025").compareTo(closed.stopProfitRatio()));
        assertEquals(0, new BigDecimal("0.92").compareTo(closed.stopLossRatio()));
    }

    @Test
    @DisplayName("止盈止损比例：修改别人的股票返回 404，不越权写入")
    void stopRatioAccountIsolation() {
        long bobId = insertUser("bob");
        buy(stockId, "10.00", 1000);

        ApiException ex = assertThrows(ApiException.class,
                () -> portfolioService.updateStockTargets(bobId, stockId, null, null,
                        new BigDecimal("1.025"), new BigDecimal("0.92")));
        assertEquals(404, ex.getStatus());
        StockMetrics m = metrics(stockId);
        assertNull(m.stopProfitRatio());
        assertNull(m.stopLossRatio());
        assertNull(m.stopProfitPrice());
    }

    @Test
    @DisplayName("止盈止损比例：导出备份携带比例字段，导入后换算结果一致")
    void stopRatioExportImportRoundTrip() {
        buy(stockId, "10.00", 1000);
        portfolioService.updateStockTargets(userId, stockId, null, null,
                new BigDecimal("1.025"), new BigDecimal("0.92"));

        ImportPayload exported = portfolioService.exportPayload(userId);
        ImportPayload.StockRow row = exported.stocks().get(0);
        assertEquals(0, new BigDecimal("1.025").compareTo(row.stopProfitRatio()));
        assertEquals(0, new BigDecimal("0.92").compareTo(row.stopLossRatio()));
        assertNull(row.stopProfitPrice());

        long bobId = insertUser("bob");
        ImportResult result = portfolioService.importPayload(bobId, exported);
        assertEquals(1, result.importedStocks());
        assertEquals(1, result.importedTrades());

        List<Stock> imported = repo.findAllStocks(bobId);
        assertEquals(1, imported.size());
        assertEquals(0, new BigDecimal("1.025").compareTo(imported.get(0).stopProfitRatio()));
        assertEquals(0, new BigDecimal("0.92").compareTo(imported.get(0).stopLossRatio()));
        assertNull(imported.get(0).stopProfitPrice());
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

    // ==================== 已清仓股票口径 ====================

    @Test
    @DisplayName("已清仓股票不计入分红测算、分组与市场统计，名称仍保留为筛选候选")
    void closedPositionExcludedFromDashboard() {
        /* 持仓中：贵州茅台（A股，未分组），10 × 1000 = 10000 市值，年分红 1.00 × 1000 = 1000 */
        buy(stockId, "10.00", 1000);
        /* 已清仓：基金（人民币），归到「已清仓组」，买入后全部卖出 */
        long closed = addStock("000002", "已清仓股票", "基金", "CNY", "5", "0.5");
        repo.updateStockGroup(userId, closed, "已清仓组");
        buy(closed, "5", 200);
        sell(closed, "5", 200);
        assertFalse(metrics(closed).hasOpenPosition());

        /* 已清仓股票当年的历史分红仍真实到账，计入 12 个月收息柱状图 */
        int year = LocalDate.now().getYear();
        LocalDate janPay = LocalDate.of(year, 1, 15);
        repo.insertDividend(closed, year + "-01-05", janPay.toString(),
                new BigDecimal("1.00"), 200, BigDecimal.ZERO, null, CREATED_AT);

        DividendDashboardResponse board = analytics.dashboard(userId);
        DividendForecastResponse forecast = board.forecast();

        /* 测算明细只包含持仓中股票：已清仓股不产生未来分红，也不计入「有预估 / 总只数」与币种汇总 */
        assertEquals(1, forecast.totalCount());
        assertEquals(1, forecast.estimatedCount());
        assertEquals(1, forecast.stocks().size());
        assertEquals(stockId, forecast.stocks().get(0).id());
        assertEquals(0, new BigDecimal("1000.00").compareTo(forecast.cnyAnnualDividend()));
        assertEquals(0, new BigDecimal("1000.00").compareTo(forecast.annualDividendByCurrency().get("CNY")));

        /* 分组 / 市场分布只统计持仓中股票，不出现只含清仓股的空分组 / 空市场 */
        HoldingsGroupResponse groups = board.groups();
        assertEquals(1, groups.groups().size());
        assertEquals("未分组", groups.groups().get(0).group());
        assertEquals(1, groups.groups().get(0).stockCount());
        /* 清仓股用过的分组名仍保留，供下拉候选 */
        assertEquals(List.of("已清仓组"), groups.knownGroups());

        HoldingsMarketResponse markets = board.markets();
        assertEquals(1, markets.markets().size());
        assertEquals("A股", markets.markets().get(0).market());
        assertEquals(1, markets.markets().get(0).stockCount());
        assertEquals(0, new BigDecimal("10000.00").compareTo(markets.markets().get(0).marketValue().get("CNY")));
        assertEquals(List.of("A股", "基金"), markets.knownMarkets());

        /* 12 个月收息按历史分红记录统计，已清仓股票当年的分红照常入账 */
        assertMonth(board.monthlyDividends().get(0), janPay, LocalDate.now(), "200.00");
    }

    // ==================== 已清仓专属指标 ====================

    @Test
    @DisplayName("持仓中：仅首次买入日期成立，清仓日期 / 持有天数 / 卖出均价均为空")
    void openPositionHasNoClosedMetrics() {
        buy(stockId, "10.00", 1000);

        StockMetrics open = metrics(stockId);
        assertTrue(open.hasOpenPosition());
        assertEquals("2026-01-05", open.firstBuyDate());
        assertNull(open.closedDate());
        assertNull(open.holdingDays());
        assertNull(open.avgSellPrice());
    }

    @Test
    @DisplayName("已清仓：清仓日期、持有天数、加权卖出均价；再次买入后清仓日期重置")
    void closedPositionMetrics() {
        buy(stockId, "10.00", 1000);
        /* 两笔不同价卖出：加权均价 = (12×600 + 11×400) ÷ 1000 = 11.6，不以最后一笔为准 */
        repo.insertTrade(stockId, "2026-02-05", "sell", new BigDecimal("12.00"), 600,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null, CREATED_AT);
        repo.insertTrade(stockId, "2026-03-05", "sell", new BigDecimal("11.00"), 400,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null, CREATED_AT);

        StockMetrics closed = metrics(stockId);
        assertFalse(closed.hasOpenPosition());
        assertEquals("2026-01-05", closed.firstBuyDate());
        /* 清仓日取把持仓卖到 0 的那一笔，而不是第一笔卖出 */
        assertEquals("2026-03-05", closed.closedDate());
        /* 2026-01-05 → 2026-03-05 = 31 + 28 = 59 天 */
        assertEquals(Integer.valueOf(59), closed.holdingDays());
        assertEquals(0, new BigDecimal("11.6000").compareTo(closed.avgSellPrice()));

        /* 再次买入视为重新开仓：清仓日期与持有天数清空，卖出均价仍按历史卖出累计 */
        repo.insertTrade(stockId, "2026-04-01", "buy", new BigDecimal("10.50"), 100,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null, CREATED_AT);
        StockMetrics reopened = metrics(stockId);
        assertTrue(reopened.hasOpenPosition());
        assertNull(reopened.closedDate());
        assertNull(reopened.holdingDays());
        assertEquals(0, new BigDecimal("11.6000").compareTo(reopened.avgSellPrice()));
    }

    @Test
    @DisplayName("无买入记录只有卖出：清仓日期与卖出均价照算，持有天数为空；日期格式非法时同样为空")
    void closedMetricsWithoutFirstBuyOrBadDate() {
        /* 卖出价 10、10 → 均价 10.0000；没有买入记录，首次买入日期为空 → 持有天数无法计算 */
        repo.insertTrade(stockId, "2026-01-05", "sell", new BigDecimal("10.00"), 100,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null, CREATED_AT);

        StockMetrics soldOnly = metrics(stockId);
        assertFalse(soldOnly.hasOpenPosition());
        assertNull(soldOnly.firstBuyDate());
        assertEquals("2026-01-05", soldOnly.closedDate());
        assertNull(soldOnly.holdingDays());
        assertEquals(0, new BigDecimal("10.0000").compareTo(soldOnly.avgSellPrice()));

        /* 买入日期 + 清仓日期中任一格式非法：持有天数解析失败返回空，但不影响清仓日期本身 */
        long bad = addStock("000003", "日期异常股票", "A股", "CNY", "5", "0");
        repo.insertTrade(bad, "2026-01-05-bad", "buy", new BigDecimal("5.00"), 100,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null, CREATED_AT);
        repo.insertTrade(bad, "2026-02-05-bad", "sell", new BigDecimal("6.00"), 100,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null, CREATED_AT);

        StockMetrics badMetrics = metrics(bad);
        assertFalse(badMetrics.hasOpenPosition());
        assertEquals("2026-02-05-bad", badMetrics.closedDate());
        assertEquals("2026-01-05-bad", badMetrics.firstBuyDate());
        assertNull(badMetrics.holdingDays());
    }
}
