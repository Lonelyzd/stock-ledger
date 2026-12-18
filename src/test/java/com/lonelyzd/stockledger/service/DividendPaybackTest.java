package com.lonelyzd.stockledger.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lonelyzd.stockledger.domain.CostBasis;
import com.lonelyzd.stockledger.dto.PortfolioResponse;
import com.lonelyzd.stockledger.dto.StockMetrics;
import com.lonelyzd.stockledger.dto.Summary;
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
import java.sql.Connection;
import java.sql.Statement;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * 分红回本进度集成测试：真实 SQLite 内存库 + 真实 SQL，覆盖净投入口径、费用影响、卖出回收超额与组合汇总。
 */
class DividendPaybackTest {

    private static final String CREATED_AT = "2026-01-01 00:00:00";

    private JdbcTemplate jdbc;
    private PortfolioRepository repo;
    private UserPrefsRepository prefs;
    private PortfolioService service;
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
        this.service = new PortfolioService(repo, new QuoteService(new ObjectMapper()), feeSettings, prefs);

        this.userId = insertUser("alice");
        this.stockId = repo.insertStock(userId, "600519", "贵州茅台", "A", "CNY",
                new BigDecimal("8.00"), "2026-01-01", null, null, null, null, CREATED_AT);
    }

    private long insertUser(String name) {
        Long id = jdbc.queryForObject(
                "INSERT INTO users (username, password_hash, created_at) VALUES (?, ?, ?) RETURNING id",
                Long.class, name, "hash", CREATED_AT);
        return id == null ? 0L : id;
    }

    private void trade(String date, String side, String price, long quantity,
                       String commission, String stampTax, String otherFee) {
        repo.insertTrade(stockId, date, side, new BigDecimal(price), quantity,
                new BigDecimal(commission), new BigDecimal(stampTax), new BigDecimal(otherFee), null, CREATED_AT);
    }

    private void buy(String date, String price, long quantity) {
        trade(date, "buy", price, quantity, "0", "0", "0");
    }

    private void sell(String date, String price, long quantity) {
        trade(date, "sell", price, quantity, "0", "0", "0");
    }

    private void dividend(String exDate, String payDate, String perShare, long quantity, String tax) {
        repo.insertDividend(stockId, exDate, payDate, new BigDecimal(perShare), quantity,
                new BigDecimal(tax), null, CREATED_AT);
    }

    private StockMetrics metrics() {
        PortfolioResponse response = service.buildPortfolio(userId);
        return response.stocks().stream().filter(m -> m.id() == stockId).findFirst()
                .orElseThrow(() -> new AssertionError("未找到目标股票指标"));
    }

    @Test
    @DisplayName("净投入 = 买入花销 - 卖出回收，分红回本进度 = 分红净额 ÷ 净投入")
    void paybackBasic() {
        buy("2026-01-05", "5.00", 1000);
        sell("2026-02-05", "8.00", 500);
        dividend("2026-03-01", "2026-03-20", "0.50", 500, "0");

        StockMetrics m = metrics();

        /* 买入 5000，卖出回收 4000，净投入 1000；分红净额 250 */
        assertEquals(0, new BigDecimal("1000").compareTo(m.netInvest()));
        assertEquals(0, new BigDecimal("250").compareTo(m.dividendNet()));
        assertNotNull(m.dividendPayback());
        assertEquals(0, new BigDecimal("0.25").compareTo(m.dividendPayback()));
    }

    @Test
    @DisplayName("买卖费用计入净投入：买入含费、卖出扣费，与成本口径一致")
    void paybackIncludesFees() {
        trade("2026-01-05", "buy", "5.00", 1000, "5.00", "0", "0");
        trade("2026-02-05", "sell", "8.00", 500, "5.00", "1.00", "0");
        dividend("2026-03-01", "2026-03-20", "0.50", 500, "50");

        StockMetrics m = metrics();

        /* 买入支出 5005，卖出净收入 4000 - 6 = 3994，净投入 1011 */
        assertEquals(0, new BigDecimal("1011").compareTo(m.netInvest()));
        /* 分红 250，扣红利税 50，净额 200 */
        assertEquals(0, new BigDecimal("200").compareTo(m.dividendNet()));
        assertEquals(0, new BigDecimal("0.1978").compareTo(m.dividendPayback().setScale(4, java.math.RoundingMode.HALF_UP)));
    }

    @Test
    @DisplayName("卖出回收已覆盖全部买入花销：净投入 ≤ 0，进度为 null 而不是负比例")
    void paybackNullWhenNoNetInvest() {
        buy("2026-01-05", "2.00", 100);
        sell("2026-02-05", "5.00", 100);
        dividend("2026-03-01", "2026-03-20", "0.10", 100, "0");

        StockMetrics m = metrics();

        assertEquals(0, new BigDecimal("-300").compareTo(m.netInvest()));
        assertNull(m.dividendPayback());
    }

    @Test
    @DisplayName("没有任何交易时净投入为 0，进度为 null")
    void paybackNullWithoutTrades() {
        StockMetrics m = metrics();

        assertEquals(0, BigDecimal.ZERO.compareTo(m.netInvest()));
        assertNull(m.dividendPayback());
    }

    @Test
    @DisplayName("组合汇总按币种累加净投入并重算进度，不做跨币种折算")
    void summaryPaybackByCurrency() {
        buy("2026-01-05", "5.00", 1000);
        sell("2026-02-05", "8.00", 500);
        dividend("2026-03-01", "2026-03-20", "0.50", 500, "0");

        long hkStock = repo.insertStock(userId, "00700", "腾讯控股", "HK", "HKD",
                new BigDecimal("300.00"), "2026-01-01", null, null, null, null, CREATED_AT);
        repo.insertTrade(hkStock, "2026-01-06", "buy", new BigDecimal("300.00"), 10,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null, CREATED_AT);
        repo.insertDividend(hkStock, "2026-04-01", "2026-04-20", new BigDecimal("5.00"), 10,
                BigDecimal.ZERO, null, CREATED_AT);

        PortfolioResponse response = service.buildPortfolio(userId);
        Summary cny = response.summary().stream().filter(s -> "CNY".equals(s.currency())).findFirst().orElseThrow();
        Summary hkd = response.summary().stream().filter(s -> "HKD".equals(s.currency())).findFirst().orElseThrow();

        assertEquals(0, new BigDecimal("1000").compareTo(cny.netInvest()));
        assertEquals(0, new BigDecimal("0.25").compareTo(cny.dividendPayback()));
        assertEquals(0, new BigDecimal("3000").compareTo(hkd.netInvest()));
        assertEquals(0, new BigDecimal("0.0167").compareTo(hkd.dividendPayback().setScale(4, java.math.RoundingMode.HALF_UP)));
    }

    @Test
    @DisplayName("分红摊薄口径下成本与进度自洽：成本 = 净投入 × (1 − 进度)")
    void dilutedDividendCostMatchesPayback() {
        prefs.saveCostBasis(userId, CostBasis.DILUTED_DIVIDEND, CREATED_AT);
        buy("2026-01-05", "5.00", 1000);
        sell("2026-02-05", "8.00", 500);
        dividend("2026-03-01", "2026-03-20", "0.50", 500, "0");

        StockMetrics m = metrics();

        /* 净投入 1000，分红 250，剩余总成本应为 750 */
        assertEquals(0, new BigDecimal("750").compareTo(m.costAmount()));
        BigDecimal expected = m.netInvest()
                .multiply(BigDecimal.ONE.subtract(m.dividendPayback()))
                .setScale(2, java.math.RoundingMode.HALF_UP);
        assertEquals(0, expected.compareTo(m.costAmount().setScale(2, java.math.RoundingMode.HALF_UP)));
    }
}
