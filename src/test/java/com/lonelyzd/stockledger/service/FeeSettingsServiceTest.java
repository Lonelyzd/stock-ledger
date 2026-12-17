package com.lonelyzd.stockledger.service;

import com.lonelyzd.stockledger.domain.UserSettings;
import com.lonelyzd.stockledger.dto.SettingsRequest;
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
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

/**
 * 费率按市场隔离的集成测试：真实 SQLite 内存库 + 真实 SQL。
 * 重点验证 ETF（基金）与股票（A股）各用各的费率，互不覆盖。
 */
class FeeSettingsServiceTest {

    private static final long USER = 1L;

    private JdbcTemplate jdbc;
    private FeeSettingsService service;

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
        jdbc.update("INSERT INTO users (username, password_hash, created_at) VALUES (?, ?, ?)",
                "alice", "hash", "2026-01-01 00:00:00");
        this.service = new FeeSettingsService(jdbc, new UserSettingsRepository(jdbc));
    }

    private static SettingsRequest request(String market, String buyRate, String sellRate,
                                           String stampTax, String transferFee, String minCommission) {
        return new SettingsRequest(market, new BigDecimal(buyRate), new BigDecimal(sellRate),
                new BigDecimal(stampTax), new BigDecimal(transferFee), new BigDecimal(minCommission), true);
    }

    private static BigDecimal amount(String value) {
        return new BigDecimal(value);
    }

    @Test
    @DisplayName("未配置时 A 股按股票默认费率，基金按 ETF 默认费率")
    void defaultsDifferByMarket() {
        UserSettings stock = service.effective(USER, "A股");
        assertEquals("A股", stock.market());
        assertEquals(0, new BigDecimal("0.05").compareTo(stock.stampTaxRate()));
        assertEquals(0, new BigDecimal("0.001").compareTo(stock.transferFeeRate()));

        UserSettings etf = service.effective(USER, "基金");
        assertEquals("基金", etf.market());
        assertEquals(0, BigDecimal.ZERO.compareTo(etf.stampTaxRate()));
        assertEquals(0, BigDecimal.ZERO.compareTo(etf.transferFeeRate()));
    }

    @Test
    @DisplayName("同一笔卖出：A 股收印花税与过户费，ETF 只收佣金")
    void quoteDiffersBetweenStockAndEtf() {
        BigDecimal turnover = amount("100000");

        FeeSettingsService.FeeQuote stock = service.quote(service.effective(USER, "A股"), "sell", turnover, "A股");
        assertEquals(0, amount("50.00").compareTo(stock.stampTax()));
        assertEquals(0, amount("1.00").compareTo(stock.transferFee()));

        FeeSettingsService.FeeQuote etf = service.quote(service.effective(USER, "基金"), "sell", turnover, "基金");
        assertEquals(0, BigDecimal.ZERO.compareTo(etf.stampTax()));
        assertEquals(0, BigDecimal.ZERO.compareTo(etf.transferFee()));
        assertEquals(0, amount("25.00").compareTo(etf.commission()));
    }

    @Test
    @DisplayName("按市场保存互不覆盖，未配置市场回落默认值")
    void saveKeepsMarketsIndependent() {
        service.save(USER, request("A股", "0.01", "0.01", "0.05", "0.001", "0"));
        service.save(USER, request("基金", "0.02", "0.02", "0", "0", "0"));

        assertEquals(0, new BigDecimal("0.01").compareTo(service.effective(USER, "A股").buyCommissionRate()));
        assertEquals(0, new BigDecimal("0.02").compareTo(service.effective(USER, "基金").buyCommissionRate()));

        // 没配置过的市场仍然是默认值，不会被 A 股或基金的配置串用
        UserSettings us = service.effective(USER, "美股");
        assertEquals(0, new BigDecimal("0.025").compareTo(us.buyCommissionRate()));
        assertEquals(0, BigDecimal.ZERO.compareTo(us.stampTaxRate()));
    }

    @Test
    @DisplayName("同一市场重复保存只更新一行，唯一键为 (user_id, market)")
    void upsertIsIdempotentPerMarket() {
        service.save(USER, request("基金", "0.02", "0.02", "0", "0", "0"));
        service.save(USER, request("基金", "0.015", "0.015", "0", "0", "0"));

        Integer rows = jdbc.queryForObject(
                "SELECT COUNT(*) FROM user_settings WHERE user_id = ? AND market = ?", Integer.class, USER, "基金");
        assertEquals(1, rows);
        assertEquals(0, new BigDecimal("0.015").compareTo(service.effective(USER, "基金").buyCommissionRate()));
    }

    @Test
    @DisplayName("ETF 别名归入基金，避免同一市场被拆成两条费率")
    void etfAliasMapsToFund() {
        service.save(USER, request("ETF", "0.008", "0.008", "0", "0", "0"));

        UserSettings etf = service.effective(USER, "ETF");
        assertEquals("基金", etf.market());
        assertEquals(0, new BigDecimal("0.008").compareTo(etf.buyCommissionRate()));
        assertEquals(0, new BigDecimal("0.008").compareTo(service.effective(USER, "基金").buyCommissionRate()));
        assertEquals("基金", service.effective(USER, "LOF").market());
    }

    @Test
    @DisplayName("GET 分组包含固定市场与用户已配置市场")
    void effectiveAllGroupsByMarket() {
        service.save(USER, request("基金", "0.02", "0.02", "0", "0", "0"));

        Map<String, UserSettings> all = service.effectiveAll(USER);
        assertNotEquals(null, all.get("A股"));
        assertEquals("基金", all.get("基金").market());
        assertEquals(0, new BigDecimal("0.02").compareTo(all.get("基金").buyCommissionRate()));
    }
}
