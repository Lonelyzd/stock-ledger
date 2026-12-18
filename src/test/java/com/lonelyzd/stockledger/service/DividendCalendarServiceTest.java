package com.lonelyzd.stockledger.service;

import com.lonelyzd.stockledger.dto.DividendCalendarResponse;
import com.lonelyzd.stockledger.repo.PortfolioRepository;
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
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 分红日历的集成测试：真实 SQLite 内存库 + 真实 SQL，覆盖归档月份、待发放标记、多币种与账户隔离。
 * 「今天」固定为 2026-12-18，避免单测随系统时间漂移。
 */
class DividendCalendarServiceTest {

    private static final String CREATED_AT = "2026-01-01 00:00:00";
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 18);

    private JdbcTemplate jdbc;
    private PortfolioRepository repo;
    private DividendCalendarService service;
    private long aliceId;
    private long bobId;
    private long cnyStockId;
    private long hkdStockId;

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
        this.service = new DividendCalendarService(repo);

        this.aliceId = insertUser("alice");
        this.bobId = insertUser("bob");
        this.cnyStockId = repo.insertStock(aliceId, "600519", "贵州茅台", "A", "CNY",
                new BigDecimal("1500.00"), "2026-01-01", null, null, null, null, CREATED_AT);
        this.hkdStockId = repo.insertStock(aliceId, "00700", "腾讯控股", "HK", "HKD",
                new BigDecimal("380.00"), "2026-01-01", null, null, null, null, CREATED_AT);
    }

    private long insertUser(String name) {
        Long id = jdbc.queryForObject(
                "INSERT INTO users (username, password_hash, created_at) VALUES (?, ?, ?) RETURNING id",
                Long.class, name, "hash", CREATED_AT);
        return id == null ? 0L : id;
    }

    private static List<DividendCalendarResponse.Item> allItems(DividendCalendarResponse cal) {
        return cal.months().stream().flatMap(m -> m.items().stream()).toList();
    }

    @Test
    @DisplayName("按到账月份归档，未到到账日的分红标记为待发放")
    void groupByPayMonthAndMarkPending() {
        repo.insertDividend(cnyStockId, "2026-09-10", "2026-09-25",
                new BigDecimal("2.0"), 1000, BigDecimal.ZERO, "已到账", CREATED_AT);
        repo.insertDividend(cnyStockId, "2026-12-10", "2026-12-30",
                new BigDecimal("1.0"), 1000, new BigDecimal("100"), "待发放", CREATED_AT);

        DividendCalendarResponse cal = service.calendar(aliceId, 2026, TODAY);

        assertEquals(2026, cal.year());
        assertEquals("2026-12-18", cal.today());
        assertEquals(12, cal.todayMonth());
        assertEquals(2, cal.totals().count());
        assertEquals(1, cal.totals().pendingCount());
        assertEquals(1, cal.totals().stockCount());
        assertEquals(new BigDecimal("2900.00"), cal.totals().cnyNet());
        assertEquals(new BigDecimal("900.00"), cal.totals().cnyPendingNet());

        DividendCalendarResponse.Month september = cal.months().get(8);
        assertEquals(1, september.count());
        assertEquals(0, september.pendingCount());
        assertEquals("9月", september.label());
        assertEquals(new BigDecimal("2000.00"), september.items().get(0).net());
        assertFalse(september.items().get(0).pending());

        DividendCalendarResponse.Month december = cal.months().get(11);
        assertEquals(1, december.pendingCount());
        assertTrue(december.items().get(0).pending());
        assertEquals(new BigDecimal("900.00"), december.items().get(0).net());
    }

    @Test
    @DisplayName("多币种按原币种分组，人民币口径不含外币")
    void keepCurrencySeparate() {
        repo.insertDividend(cnyStockId, "2026-06-10", "2026-06-25",
                new BigDecimal("2.0"), 1000, BigDecimal.ZERO, null, CREATED_AT);
        repo.insertDividend(hkdStockId, "2026-09-01", "2026-09-20",
                new BigDecimal("2.0"), 500, new BigDecimal("50"), null, CREATED_AT);

        DividendCalendarResponse cal = service.calendar(aliceId, 2026, TODAY);

        assertEquals(new BigDecimal("2000.00"), cal.totals().cnyNet());
        assertEquals(new BigDecimal("2000.00"), cal.totals().netByCurrency().get("CNY"));
        assertEquals(new BigDecimal("950.00"), cal.totals().netByCurrency().get("HKD"));
        assertEquals(2, cal.totals().stockCount());
        assertEquals(2, cal.byStock().size());

        DividendCalendarResponse.StockRow hkRow = cal.byStock().stream()
                .filter(r -> "HKD".equals(r.currency())).findFirst().orElseThrow();
        assertEquals(1, hkRow.count());
        assertEquals(new BigDecimal("950.00"), hkRow.net());
        assertEquals("00700", hkRow.code());
    }

    @Test
    @DisplayName("到账日格式非法时回退到除权日归档，不落到 1 月")
    void fallbackToExDate() {
        repo.insertDividend(cnyStockId, "2026-06-05", "2026/6/5",
                new BigDecimal("1.5"), 1000, BigDecimal.ZERO, "脏数据", CREATED_AT);

        DividendCalendarResponse cal = service.calendar(aliceId, 2026, TODAY);

        assertEquals(1, cal.totals().count());
        assertEquals(0, cal.months().get(0).count(), "不应因为到账日非法就丢到 1 月");
        DividendCalendarResponse.Month june = cal.months().get(5);
        assertEquals(1, june.count());
        assertEquals("贵州茅台", june.items().get(0).name());
        assertEquals(new BigDecimal("1500.00"), june.items().get(0).net());
    }

    @Test
    @DisplayName("年份可切换，范围覆盖数据年份与今年")
    void switchYearAndRange() {
        repo.insertDividend(cnyStockId, "2025-05-10", "2025-05-30",
                new BigDecimal("1.0"), 1000, BigDecimal.ZERO, null, CREATED_AT);

        DividendCalendarResponse cal2025 = service.calendar(aliceId, 2025, TODAY);
        assertEquals(2025, cal2025.year());
        assertEquals(1, cal2025.totals().count());
        assertEquals(1, cal2025.months().get(4).count());
        assertEquals(2025, cal2025.minYear());
        assertEquals(2026, cal2025.maxYear());

        DividendCalendarResponse cal2026 = service.calendar(aliceId, 2026, TODAY);
        assertEquals(0, cal2026.totals().count());
        assertTrue(allItems(cal2026).isEmpty());

        DividendCalendarResponse calDefault = service.calendar(aliceId, null, TODAY);
        assertEquals(2026, calDefault.year());
    }

    @Test
    @DisplayName("其他账户的分红不会出现在日历里")
    void isolateByUser() {
        long bobStock = repo.insertStock(bobId, "000001", "平安银行", "A", "CNY",
                BigDecimal.TEN, "2026-01-01", null, null, null, null, CREATED_AT);
        repo.insertDividend(bobStock, "2026-03-01", "2026-03-20",
                new BigDecimal("1.0"), 100, BigDecimal.ZERO, null, CREATED_AT);
        repo.insertDividend(cnyStockId, "2026-03-01", "2026-03-20",
                new BigDecimal("1.0"), 1000, BigDecimal.ZERO, null, CREATED_AT);

        DividendCalendarResponse cal = service.calendar(aliceId, 2026, TODAY);

        assertEquals(1, cal.totals().count());
        assertEquals(new BigDecimal("1000.00"), cal.totals().cnyNet());
        assertEquals(1, cal.byStock().size());
    }
}
