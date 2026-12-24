package com.lonelyzd.stockledger.service;

import com.lonelyzd.stockledger.dto.DividendTaxExemptionResponse;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 分红税豁免的集成测试：真实 SQLite 内存库 + 真实 SQL + 固定「今天」2026-12-18。
 * 覆盖三档税率与自然月 / 自然年边界、FIFO 覆盖与部分卖出、当前可免税卖出股数、
 * 已清仓历史、日期缺失 / 非法兜底、无买入记录、多币种、手填税差额与账户隔离。
 */
class DividendTaxExemptionTest {

    private static final String CREATED_AT = "2026-01-01 00:00:00";
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 18);

    private JdbcTemplate jdbc;
    private PortfolioRepository repo;
    private DividendTaxExemptionService service;
    private long aliceId;
    private long bobId;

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
        this.service = new DividendTaxExemptionService(repo);
        this.aliceId = insertUser("alice");
        this.bobId = insertUser("bob");
    }

    private long insertUser(String name) {
        Long id = jdbc.queryForObject(
                "INSERT INTO users (username, password_hash, created_at) VALUES (?, ?, ?) RETURNING id",
                Long.class, name, "hash", CREATED_AT);
        return id == null ? 0L : id;
    }

    private long stock(long userId, String code, String currency) {
        return repo.insertStock(userId, code, "测试" + code, "A股", currency,
                new BigDecimal("10.00"), "2026-01-01", null, null, null, null, CREATED_AT);
    }

    private void buy(long stockId, String date, long qty) {
        repo.insertTrade(stockId, date, "buy", new BigDecimal("10.00"), qty,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null, CREATED_AT);
    }

    private void sell(long stockId, String date, long qty) {
        repo.insertTrade(stockId, date, "sell", new BigDecimal("12.00"), qty,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null, CREATED_AT);
    }

    private void dividend(long stockId, String exDate, String payDate, String perShare, long qty, String tax) {
        repo.insertDividend(stockId, exDate, payDate, new BigDecimal(perShare), qty,
                tax == null ? BigDecimal.ZERO : new BigDecimal(tax), null, CREATED_AT);
    }

    private static DividendTaxExemptionResponse.StockRow row(DividendTaxExemptionResponse res, String code) {
        return res.stocks().stream().filter(r -> code.equals(r.code())).findFirst().orElseThrow();
    }

    @Test
    @DisplayName("三档税率与自然月 / 自然年边界：恰好 1 个月按 20%，恰好 1 年按 10%，超过 1 天才免税")
    void tierBoundariesAtDividendExDate() {
        long s1 = stock(aliceId, "S1", "CNY");
        buy(s1, "2026-05-10", 100);
        dividend(s1, "2026-06-10", "2026-06-25", "1.00", 100, null); // 恰好 1 个月（含）→ 20%

        long s2 = stock(aliceId, "S2", "CNY");
        buy(s2, "2026-05-09", 100);
        dividend(s2, "2026-06-10", "2026-06-25", "1.00", 100, null); // 1 个月 + 1 天 → 10%

        long s3 = stock(aliceId, "S3", "CNY");
        buy(s3, "2025-06-10", 100);
        dividend(s3, "2026-06-10", "2026-06-25", "1.00", 100, null); // 恰好 1 年（含）→ 10%

        long s4 = stock(aliceId, "S4", "CNY");
        buy(s4, "2025-06-09", 100);
        dividend(s4, "2026-06-10", "2026-06-25", "1.00", 100, null); // 1 年 + 1 天 → 免征

        DividendTaxExemptionResponse res = service.taxExemption(aliceId, TODAY);
        assertEquals("2026-12-18", res.today());
        assertEquals(4, res.stockCount());
        assertEquals(4, res.totals().dividendCount());

        DividendTaxExemptionResponse.StockRow r1 = row(res, "S1");
        DividendTaxExemptionResponse.DividendRow d1 = r1.dividends().get(0);
        assertEquals(100, d1.tier1Shares());
        assertEquals(0, d1.tier2Shares());
        assertEquals(0, d1.tier3Shares());
        assertEquals(new BigDecimal("20.00"), d1.estimatedTax());
        assertEquals(new BigDecimal("0.00"), d1.taxSaved());
        assertFalse(d1.dateAssumed());

        DividendTaxExemptionResponse.StockRow r2 = row(res, "S2");
        assertEquals(100, r2.dividends().get(0).tier2Shares());
        assertEquals(new BigDecimal("10.00"), r2.dividends().get(0).estimatedTax());
        assertEquals(new BigDecimal("10.00"), r2.dividends().get(0).taxSaved());

        DividendTaxExemptionResponse.StockRow r3 = row(res, "S3");
        assertEquals(100, r3.dividends().get(0).tier2Shares());
        assertEquals(0, r3.dividends().get(0).tier3Shares());
        assertEquals(new BigDecimal("10.00"), r3.dividends().get(0).estimatedTax());

        DividendTaxExemptionResponse.StockRow r4 = row(res, "S4");
        assertEquals(100, r4.dividends().get(0).tier3Shares());
        assertEquals(new BigDecimal("0.00"), r4.dividends().get(0).estimatedTax());
        assertEquals(new BigDecimal("20.00"), r4.dividends().get(0).taxSaved());
        assertEquals(100, r4.exemptDividendShares());

        assertEquals(new BigDecimal("400.00"), res.totals().dividendGrossByCurrency().get("CNY"));
        assertEquals(new BigDecimal("40.00"), res.totals().estimatedTaxByCurrency().get("CNY"));
        assertEquals(new BigDecimal("40.00"), res.totals().taxSavedByCurrency().get("CNY"));
        assertEquals(100, res.totals().exemptDividendShares());
    }

    @Test
    @DisplayName("FIFO：卖出先扣最早买入的批次，分红覆盖按剩余批次先后逐档计算")
    void fifoConsumesOldestLotsFirst() {
        long s = stock(aliceId, "F1", "CNY");
        buy(s, "2024-01-10", 100);   // 最早买入
        buy(s, "2025-09-01", 100);   // 第二早
        buy(s, "2026-05-20", 100);   // 最新
        /* 除权日 2026-06-10：
         * 2024-01-10 批 > 1 年 → 免征
         * 2025-09-01 批 > 1 个月且 ≤ 1 年 → 10%
         * 2026-05-20 批 ≤ 1 个月（2026-06-20 才满）→ 20%
         * 分红 250 股按 FIFO 覆盖：前 100 免征、中 100 按 10%、后 50 按 20% */
        dividend(s, "2026-06-10", "2026-06-25", "2.00", 250, null);

        DividendTaxExemptionResponse res = service.taxExemption(aliceId, TODAY);
        DividendTaxExemptionResponse.DividendRow d = row(res, "F1").dividends().get(0);

        assertEquals(250, d.quantity());
        assertEquals(new BigDecimal("500.00"), d.gross());
        assertEquals(50, d.tier1Shares());
        assertEquals(100, d.tier2Shares());
        assertEquals(100, d.tier3Shares());
        assertEquals(0, d.unmatchedShares());
        assertEquals(new BigDecimal("20.00"), d.tier1Tax());   // 50 × 2 × 20%
        assertEquals(new BigDecimal("20.00"), d.tier2Tax());   // 100 × 2 × 10%
        assertEquals(new BigDecimal("40.00"), d.estimatedTax());
        assertEquals(new BigDecimal("60.00"), d.taxSaved());   // 500×20% − 40
        assertEquals(d.quantity(), d.tier1Shares() + d.tier2Shares() + d.tier3Shares() + d.unmatchedShares());
    }

    @Test
    @DisplayName("FIFO：卖出 100 股扣掉 2025 年的老批后，分红只剩 2026 年批按 10% 计税")
    void sellConsumesOldestLotBeforeDividend() {
        long s = stock(aliceId, "F2", "CNY");
        buy(s, "2025-03-01", 100);
        buy(s, "2026-05-01", 100);
        sell(s, "2026-05-15", 100); // 扣掉 2025-03-01 批
        dividend(s, "2026-06-10", "2026-06-25", "1.50", 100, null); // 剩余批 2026-05-01 → 1 个月 + 9 天

        DividendTaxExemptionResponse res = service.taxExemption(aliceId, TODAY);
        DividendTaxExemptionResponse.StockRow r = row(res, "F2");
        DividendTaxExemptionResponse.DividendRow d = r.dividends().get(0);

        assertEquals(0, d.tier1Shares());
        assertEquals(100, d.tier2Shares());
        assertEquals(0, d.tier3Shares());
        assertEquals(new BigDecimal("15.00"), d.estimatedTax()); // 100 × 1.5 × 10%
        assertEquals(100, r.quantity());
        assertEquals(0, r.exemptShares());
        assertEquals(100, r.midTermShares());
        assertEquals(1, r.batches().size());
        assertEquals("2026-05-01", r.batches().get(0).buyDate());
    }

    @Test
    @DisplayName("部分卖出后老批仍有剩余：分红免税档按剩余 100 股判定")
    void partialSellLeavesExemptLot() {
        long s = stock(aliceId, "F3", "CNY");
        buy(s, "2025-01-10", 150);
        sell(s, "2026-01-05", 50); // 剩余 100 股仍为 2025-01-10 批
        dividend(s, "2026-06-10", "2026-06-25", "3.00", 100, null);

        DividendTaxExemptionResponse res = service.taxExemption(aliceId, TODAY);
        DividendTaxExemptionResponse.StockRow r = row(res, "F3");
        DividendTaxExemptionResponse.DividendRow d = r.dividends().get(0);

        assertEquals(100, d.tier3Shares());
        assertEquals(0, d.estimatedTax().signum());
        assertEquals(new BigDecimal("60.00"), d.taxSaved()); // 100 × 3 × 20%
        assertEquals(100, r.quantity());
        assertEquals(100, r.exemptShares());
    }

    @Test
    @DisplayName("有分红记录的股票：当前可免税卖出股数按今天判定，恰好满 1 年仍属 10% 档，严格超过才免税")
    void currentExemptSharesByToday() {
        long s = stock(aliceId, "T1", "CNY");
        buy(s, "2025-12-17", 100); // 已超 1 年 → 免税
        buy(s, "2025-12-18", 100); // 恰好满 1 年 → 10% 档，不可免税
        buy(s, "2026-11-17", 100); // 已超 1 个月 → 10% 档
        buy(s, "2026-11-18", 100); // 恰好满 1 个月 → 20% 档
        buy(s, "2026-12-01", 100); // ≤ 1 个月 → 20% 档
        /* 只要该股票存在任意一笔分红记录，就按持股期限分档（无分红记录的股票才全部持仓免税） */
        dividend(s, "2026-12-10", "2026-12-15", "1.00", 500, null);

        DividendTaxExemptionResponse res = service.taxExemption(aliceId, TODAY);
        DividendTaxExemptionResponse.StockRow r = row(res, "T1");

        assertEquals(500, r.quantity());
        assertTrue(r.hasOpenPosition());
        assertEquals(100, r.exemptShares());
        assertEquals(200, r.midTermShares()); // 2025-12-18 恰好满 1 年 + 2026-11-17 已超 1 个月
        assertEquals(200, r.shortTermShares()); // 2026-11-18 恰好满 1 个月 + 2026-12-01
        assertEquals(5, r.batches().size());

        DividendTaxExemptionResponse.BatchRow first = r.batches().get(0);
        assertEquals("2025-12-17", first.buyDate());
        assertEquals(100, first.remainingQty());
        assertEquals(366, first.holdingDays()); // 2025-12-17 → 2026-12-18 跨过 2026-12-17
        assertEquals("exempt", first.tier());
        assertTrue(first.exemptByToday());

        DividendTaxExemptionResponse.BatchRow second = r.batches().get(1);
        assertEquals("2025-12-18", second.buyDate());
        assertEquals(365, second.holdingDays());
        assertEquals("mid", second.tier());
        assertFalse(second.exemptByToday());

        DividendTaxExemptionResponse.BatchRow last = r.batches().get(4);
        assertEquals("2026-12-01", last.buyDate());
        assertEquals(17, last.holdingDays());
        assertEquals("short", last.tier());
        assertFalse(last.exemptByToday());

        assertEquals(1, res.exemptStockCount());
        assertEquals(100, res.totals().exemptShares());
    }

    @Test
    @DisplayName("无分红记录：持股不足 1 年也全部剩余持仓计入可免税卖出，批次统一为 exempt")
    void noDividendRecordAllHoldingsExempt() {
        long s = stock(aliceId, "N1", "CNY");
        buy(s, "2026-12-16", 100); // 仅 2 天
        buy(s, "2026-12-01", 100); // 仅 17 天

        DividendTaxExemptionResponse res = service.taxExemption(aliceId, TODAY);
        DividendTaxExemptionResponse.StockRow r = row(res, "N1");

        assertTrue(r.noDividendRecord());
        assertEquals(200, r.quantity());
        assertTrue(r.hasOpenPosition());
        assertEquals(200, r.exemptShares());
        assertEquals(0, r.shortTermShares());
        assertEquals(0, r.midTermShares());
        assertEquals(2, r.batches().size());
        for (DividendTaxExemptionResponse.BatchRow b : r.batches()) {
            assertEquals("exempt", b.tier());
            assertTrue(b.exemptByToday());
        }
        assertEquals(17, r.batches().get(0).holdingDays()); // 2026-12-01 先入队（按交易日期排序）
        assertEquals("2026-12-01", r.batches().get(0).buyDate());
        assertEquals(2, r.batches().get(1).holdingDays());
        assertNull(r.lastExDate());
        assertTrue(r.dividends().isEmpty());

        assertEquals(1, res.exemptStockCount());
        assertEquals(200, res.totals().exemptShares());
        assertEquals(0, res.totals().dividendCount());
        assertEquals(new BigDecimal("0.00"), res.totals().estimatedTaxByCurrency().get("CNY"));
    }

    @Test
    @DisplayName("无分红记录：部分卖出后剩余持仓仍全部免税，卖出按 FIFO 扣减最早批次")
    void noDividendRecordPartialSellStillExempt() {
        long s = stock(aliceId, "N2", "CNY");
        buy(s, "2026-11-02", 100);
        buy(s, "2026-12-10", 100);
        sell(s, "2026-12-15", 100); // 扣掉 2026-11-02 批

        DividendTaxExemptionResponse res = service.taxExemption(aliceId, TODAY);
        DividendTaxExemptionResponse.StockRow r = row(res, "N2");

        assertTrue(r.noDividendRecord());
        assertEquals(100, r.quantity());
        assertEquals(100, r.exemptShares());
        assertEquals(0, r.shortTermShares());
        assertEquals(0, r.midTermShares());
        assertEquals(1, r.batches().size());
        assertEquals("2026-12-10", r.batches().get(0).buyDate());
        assertEquals(8, r.batches().get(0).holdingDays());
        assertEquals("exempt", r.batches().get(0).tier());
        assertTrue(r.batches().get(0).exemptByToday());
        assertEquals(100, res.totals().exemptShares());
        assertEquals(1, res.exemptStockCount());
    }

    @Test
    @DisplayName("无分红记录：已清仓时 exemptShares=0、无剩余批次，但仍标记 noDividendRecord 且不计入可免税股票")
    void noDividendRecordClosedPosition() {
        long s = stock(aliceId, "N3", "CNY");
        buy(s, "2026-11-02", 100);
        sell(s, "2026-12-15", 100);

        DividendTaxExemptionResponse res = service.taxExemption(aliceId, TODAY);
        DividendTaxExemptionResponse.StockRow r = row(res, "N3");

        assertTrue(r.noDividendRecord());
        assertEquals(0, r.quantity());
        assertFalse(r.hasOpenPosition());
        assertEquals(0, r.exemptShares());
        assertEquals(0, r.shortTermShares());
        assertEquals(0, r.midTermShares());
        assertTrue(r.batches().isEmpty());
        assertTrue(r.dividends().isEmpty());
        assertEquals(0, res.exemptStockCount());
        assertEquals(0, res.totals().exemptShares());
    }

    @Test
    @DisplayName("有分红记录但当前不满 1 年：exemptShares 仍为 0，无分红例外不适用于有分红记录的股票")
    void withDividendRecordShortHoldingNotExempt() {
        long s = stock(aliceId, "H1", "CNY");
        buy(s, "2026-11-20", 100);
        dividend(s, "2026-12-01", "2026-12-15", "1.00", 100, null);

        DividendTaxExemptionResponse res = service.taxExemption(aliceId, TODAY);
        DividendTaxExemptionResponse.StockRow r = row(res, "H1");

        assertFalse(r.noDividendRecord());
        assertEquals(100, r.quantity());
        assertEquals(0, r.exemptShares());
        assertEquals(100, r.shortTermShares());
        assertEquals(0, r.midTermShares());
        assertEquals("short", r.batches().get(0).tier());
        assertFalse(r.batches().get(0).exemptByToday());
        assertEquals(0, res.exemptStockCount());
        assertEquals(0, res.totals().exemptShares());
        assertEquals(new BigDecimal("20.00"), r.dividends().get(0).estimatedTax());
    }

    @Test
    @DisplayName("已清仓：无剩余批次与可免税股数，但历史分红判定仍保留")
    void closedPositionKeepsHistoryButNoExemptShares() {
        long s = stock(aliceId, "C1", "CNY");
        buy(s, "2024-01-10", 100);
        dividend(s, "2025-06-10", "2025-06-25", "2.00", 100, null); // 持股 1 年 5 个月 → 免征
        sell(s, "2026-01-05", 100);

        DividendTaxExemptionResponse res = service.taxExemption(aliceId, TODAY);
        DividendTaxExemptionResponse.StockRow r = row(res, "C1");

        assertEquals(0, r.quantity());
        assertFalse(r.hasOpenPosition());
        assertEquals(0, r.exemptShares());
        assertEquals(0, r.shortTermShares());
        assertEquals(0, r.midTermShares());
        assertTrue(r.batches().isEmpty());
        assertEquals(1, r.dividends().size());
        assertEquals(100, r.dividends().get(0).tier3Shares());
        assertEquals(0, r.dividends().get(0).estimatedTax().signum());
        assertEquals(new BigDecimal("40.00"), r.dividends().get(0).taxSaved());
        assertEquals("2025-06-10", r.lastExDate());
        assertEquals(0, res.exemptStockCount());
    }

    @Test
    @DisplayName("除权日缺失时回退到账日判定并标记 dateAssumed；两者都非法时整笔按 20% 兜底")
    void missingOrInvalidExDateFallback() {
        long s = stock(aliceId, "D1", "CNY");
        buy(s, "2026-06-01", 100);
        dividend(s, null, "2026-06-25", "1.00", 100, null); // 无除权日 → 用 2026-06-25 判定（≤1 个月 → 20%）

        long s2 = stock(aliceId, "D2", "CNY");
        buy(s2, "2026-05-20", 100);
        dividend(s2, "2026-06-05", "2026/6/25", "1.00", 100, null); // 除权日有效，优先用除权日（≤1 个月 → 20%）

        long s3 = stock(aliceId, "D3", "CNY");
        buy(s3, "2025-01-10", 100);
        dividend(s3, "2026/6/10", "not-a-date", "1.00", 100, null); // 两者都非法 → 整笔按 20% 兜底

        DividendTaxExemptionResponse res = service.taxExemption(aliceId, TODAY);

        DividendTaxExemptionResponse.DividendRow d1 = row(res, "D1").dividends().get(0);
        assertTrue(d1.dateAssumed());
        assertEquals(100, d1.tier1Shares());
        assertEquals(0, d1.unmatchedShares());
        assertEquals(new BigDecimal("20.00"), d1.estimatedTax());
        assertEquals("2026-06-25", row(res, "D1").lastExDate());

        DividendTaxExemptionResponse.DividendRow d2 = row(res, "D2").dividends().get(0);
        assertFalse(d2.dateAssumed());
        assertEquals(100, d2.tier1Shares());
        assertEquals(new BigDecimal("20.00"), d2.estimatedTax());

        DividendTaxExemptionResponse.DividendRow d3 = row(res, "D3").dividends().get(0);
        assertTrue(d3.dateAssumed());
        assertEquals(0, d3.tier1Shares());
        assertEquals(0, d3.tier2Shares());
        assertEquals(0, d3.tier3Shares());
        assertEquals(100, d3.unmatchedShares());
        assertEquals(new BigDecimal("20.00"), d3.estimatedTax());
        assertEquals(new BigDecimal("0.00"), d3.taxSaved());
        assertNull(row(res, "D3").lastExDate());
    }

    @Test
    @DisplayName("分红股数超出当时持仓或完全没有买入记录：不足部分按 20% 兜底且四档之和等于分红股数")
    void unmatchedSharesFallback() {
        long s = stock(aliceId, "U1", "CNY");
        buy(s, "2026-05-01", 100); // 除权 2026-06-10 时为 1 个月 + 9 天 → 10% 档
        dividend(s, "2026-06-10", "2026-06-25", "1.00", 150, null);

        long s2 = stock(aliceId, "U2", "CNY");
        dividend(s2, "2026-06-10", "2026-06-25", "1.00", 100, null); // 无买入记录

        DividendTaxExemptionResponse res = service.taxExemption(aliceId, TODAY);

        DividendTaxExemptionResponse.DividendRow d1 = row(res, "U1").dividends().get(0);
        assertEquals(0, d1.tier1Shares());
        assertEquals(100, d1.tier2Shares());
        assertEquals(50, d1.unmatchedShares());
        assertEquals(new BigDecimal("10.00"), d1.tier1Tax()); // 兜底 50 × 1 × 20%
        assertEquals(new BigDecimal("10.00"), d1.tier2Tax()); // 100 × 1 × 10%
        assertEquals(new BigDecimal("20.00"), d1.estimatedTax());
        assertEquals(new BigDecimal("10.00"), d1.taxSaved()); // 30 − 20
        assertEquals(150, d1.tier1Shares() + d1.tier2Shares() + d1.tier3Shares() + d1.unmatchedShares());

        DividendTaxExemptionResponse.DividendRow d2 = row(res, "U2").dividends().get(0);
        assertEquals(100, d2.unmatchedShares());
        assertEquals(new BigDecimal("20.00"), d2.estimatedTax());
        assertEquals(new BigDecimal("0.00"), d2.taxSaved());
        DividendTaxExemptionResponse.StockRow r2 = row(res, "U2");
        assertFalse(r2.hasOpenPosition());
        assertEquals(0, r2.quantity());
    }

    @Test
    @DisplayName("除权日当天买入不享有本次分红，当天卖出仍然享有")
    void buyOnExDateNotEntitledSellOnExDateEntitled() {
        long s = stock(aliceId, "E1", "CNY");
        buy(s, "2026-06-10", 100); // 除权日当天买入 → 不计入
        dividend(s, "2026-06-10", "2026-06-25", "1.00", 100, null);

        long s2 = stock(aliceId, "E2", "CNY");
        buy(s2, "2025-01-10", 100);
        sell(s2, "2026-06-10", 100); // 除权日当天卖出 → 仍计入
        dividend(s2, "2026-06-10", "2026-06-25", "1.00", 100, null);

        DividendTaxExemptionResponse res = service.taxExemption(aliceId, TODAY);

        DividendTaxExemptionResponse.DividendRow d1 = row(res, "E1").dividends().get(0);
        assertEquals(0, d1.tier1Shares() + d1.tier2Shares() + d1.tier3Shares());
        assertEquals(100, d1.unmatchedShares());
        assertEquals(new BigDecimal("20.00"), d1.estimatedTax());

        DividendTaxExemptionResponse.DividendRow d2 = row(res, "E2").dividends().get(0);
        assertEquals(100, d2.tier3Shares());
        assertEquals(new BigDecimal("0.00"), d2.estimatedTax());
        assertEquals(0, row(res, "E2").quantity()); // 卖出后当前无持仓
        assertEquals(0, row(res, "E2").exemptShares());
    }

    @Test
    @DisplayName("手填税与估算税的差额，多币种按原币种分组不折算")
    void recordedTaxDiffAndCurrencyGrouping() {
        long cny = stock(aliceId, "M1", "CNY");
        buy(cny, "2025-01-10", 100);
        dividend(cny, "2026-06-10", "2026-06-25", "1.00", 100, "0"); // 免征，手填 0

        long hkd = stock(aliceId, "M2", "HKD");
        buy(hkd, "2026-05-20", 100);
        dividend(hkd, "2026-06-10", "2026-06-25", "2.00", 100, "30"); // 20% 档，估算 40，手填 30

        DividendTaxExemptionResponse res = service.taxExemption(aliceId, TODAY);

        DividendTaxExemptionResponse.DividendRow dCny = row(res, "M1").dividends().get(0);
        assertEquals(new BigDecimal("0.00"), dCny.recordedTax());
        assertEquals(new BigDecimal("0.00"), dCny.taxDiff());

        DividendTaxExemptionResponse.StockRow rHkd = row(res, "M2");
        assertEquals("HKD", rHkd.currency());
        DividendTaxExemptionResponse.DividendRow dHkd = rHkd.dividends().get(0);
        assertEquals(new BigDecimal("40.00"), dHkd.estimatedTax());
        assertEquals(new BigDecimal("30.00"), dHkd.recordedTax());
        assertEquals(new BigDecimal("-10.00"), dHkd.taxDiff()); // 手填少 10
        assertEquals(new BigDecimal("30.00"), rHkd.recordedTax());

        assertEquals(new BigDecimal("100.00"), res.totals().dividendGrossByCurrency().get("CNY"));
        assertEquals(new BigDecimal("200.00"), res.totals().dividendGrossByCurrency().get("HKD"));
        assertEquals(new BigDecimal("0.00"), res.totals().estimatedTaxByCurrency().get("CNY"));
        assertEquals(new BigDecimal("40.00"), res.totals().estimatedTaxByCurrency().get("HKD"));
        assertEquals(new BigDecimal("30.00"), res.totals().recordedTaxByCurrency().get("HKD"));
        assertEquals(new BigDecimal("20.00"), res.totals().taxSavedByCurrency().get("CNY"));
        assertEquals(new BigDecimal("0.00"), res.totals().taxSavedByCurrency().get("HKD"));
    }

    @Test
    @DisplayName("没有任何交易与分红的股票不计入；其他账户的数据不会混入")
    void skipEmptyStocksAndIsolateByUser() {
        stock(aliceId, "EMPTY", "CNY"); // 无交易无分红，应跳过

        long bobStock = stock(bobId, "BOB1", "CNY");
        buy(bobStock, "2024-01-10", 1000);
        dividend(bobStock, "2026-06-10", "2026-06-25", "2.00", 1000, "0");

        long aliceStock = stock(aliceId, "A1", "CNY");
        buy(aliceStock, "2025-01-10", 100);

        DividendTaxExemptionResponse res = service.taxExemption(aliceId, TODAY);

        assertEquals(1, res.stockCount());
        assertEquals(1, res.stocks().size());
        assertEquals("A1", res.stocks().get(0).code());
        assertTrue(res.stocks().get(0).noDividendRecord());
        assertEquals(0, res.stocks().get(0).shortTermShares());
        assertEquals(0, res.stocks().get(0).midTermShares());
        assertEquals("exempt", res.stocks().get(0).batches().get(0).tier());
        assertEquals(0, res.totals().dividendCount());
        assertEquals(100, res.totals().exemptShares());
        assertEquals(0, res.stocks().stream().filter(r -> "BOB1".equals(r.code())).count());
    }

    @Test
    @DisplayName("tierAt 自然月 / 自然年边界：月末与闰年按 LocalDate.plusMonths / plusYears 计算")
    void tierAtCalendarBoundaries() {
        LocalDate buy = LocalDate.of(2026, 1, 31);
        assertEquals("short", DividendTaxExemptionService.tierAt(buy, LocalDate.of(2026, 2, 28)));
        assertEquals("mid", DividendTaxExemptionService.tierAt(buy, LocalDate.of(2026, 3, 1)));
        assertEquals("mid", DividendTaxExemptionService.tierAt(buy, LocalDate.of(2027, 1, 31)));
        assertEquals("exempt", DividendTaxExemptionService.tierAt(buy, LocalDate.of(2027, 2, 1)));

        LocalDate leap = LocalDate.of(2024, 2, 29);
        assertEquals("mid", DividendTaxExemptionService.tierAt(leap, LocalDate.of(2025, 2, 28)));
        assertEquals("exempt", DividendTaxExemptionService.tierAt(leap, LocalDate.of(2025, 3, 1)));
    }
}
