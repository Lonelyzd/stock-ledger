package com.lonelyzd.stockledger.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lonelyzd.stockledger.domain.CostBasis;
import com.lonelyzd.stockledger.dto.CostHistoryResponse;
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
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 单股成本变动序列的集成测试：真实 SQLite 内存库 + 真实 SQL，覆盖三种口径下的逐笔成本、分红计入时点、清仓断点与账户隔离。
 */
class CostHistoryServiceTest {

    private static final String CREATED_AT = "2026-01-01 00:00:00";

    private JdbcTemplate jdbc;
    private PortfolioRepository repo;
    private UserPrefsRepository prefs;
    private PortfolioService service;
    private long aliceId;
    private long bobId;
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

        this.aliceId = insertUser("alice");
        this.bobId = insertUser("bob");
        this.stockId = repo.insertStock(aliceId, "600519", "贵州茅台", "A", "CNY",
                new BigDecimal("1500.00"), "2026-01-01", null, null, null, null, CREATED_AT);
    }

    private long insertUser(String name) {
        Long id = jdbc.queryForObject(
                "INSERT INTO users (username, password_hash, created_at) VALUES (?, ?, ?) RETURNING id",
                Long.class, name, "hash", CREATED_AT);
        return id == null ? 0L : id;
    }

    private void buy(String date, String price, long quantity) {
        repo.insertTrade(stockId, date, "buy", new BigDecimal(price), quantity,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null, CREATED_AT);
    }

    private void sell(String date, String price, long quantity) {
        repo.insertTrade(stockId, date, "sell", new BigDecimal(price), quantity,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null, CREATED_AT);
    }

    private static CostHistoryResponse.Point tradePoint(CostHistoryResponse history, int index) {
        return history.points().get(index);
    }

    private static CostHistoryResponse.Point lastPoint(CostHistoryResponse history) {
        List<CostHistoryResponse.Point> points = history.points();
        return points.get(points.size() - 1);
    }

    @Test
    @DisplayName("加权平均口径：每笔成交后按均价重算，卖出同步结算已实现盈亏，末尾补当前点")
    void averageBasisPerTrade() {
        buy("2026-01-05", "5.00", 1000);
        buy("2026-02-05", "6.00", 1000);
        sell("2026-03-05", "8.00", 500);

        CostHistoryResponse history = service.costHistory(aliceId, stockId);

        assertEquals(CostBasis.AVERAGE.code(), history.costBasis());
        assertEquals(3, history.tradeCount());
        assertEquals(4, history.points().size(), "3 笔交易 + 1 个当前点");
        assertFalse(tradePoint(history, 0).current());
        assertTrue(lastPoint(history).current());

        assertEquals(0, new BigDecimal("5.00").compareTo(tradePoint(history, 0).costPerShare()));
        assertEquals(1000, tradePoint(history, 0).positionAfter());
        assertEquals(0, new BigDecimal("5.50").compareTo(tradePoint(history, 1).costPerShare()));
        assertEquals(2000, tradePoint(history, 1).positionAfter());
        assertEquals(0, new BigDecimal("5.50").compareTo(tradePoint(history, 2).costPerShare()));
        assertEquals(1500, tradePoint(history, 2).positionAfter());
        assertEquals(0, new BigDecimal("1250.00").compareTo(tradePoint(history, 2).realizedPnl()));
        /* 当前点与最后一笔交易口径一致 */
        assertEquals(0, new BigDecimal("5.50").compareTo(lastPoint(history).costPerShare()));
        assertEquals(0, new BigDecimal("1250.00").compareTo(lastPoint(history).realizedPnl()));
        assertEquals(0, new BigDecimal("1500.00").compareTo(history.currentPrice()));
    }

    @Test
    @DisplayName("摊薄口径：卖出收入冲减成本，不回填已实现盈亏")
    void dilutedBasisPerTrade() {
        prefs.saveCostBasis(aliceId, CostBasis.DILUTED, CREATED_AT);
        buy("2026-01-05", "5.00", 1000);
        sell("2026-02-05", "8.00", 500);

        CostHistoryResponse history = service.costHistory(aliceId, stockId);

        assertEquals(CostBasis.DILUTED.code(), history.costBasis());
        assertEquals(0, new BigDecimal("5.00").compareTo(tradePoint(history, 0).costPerShare()));
        /* 卖出后成本 5000 - 4000 = 1000，摊到 500 股即 2.00 */
        assertEquals(0, new BigDecimal("2.00").compareTo(tradePoint(history, 1).costPerShare()));
        assertEquals(0, BigDecimal.ZERO.compareTo(tradePoint(history, 1).realizedPnl()));
        assertEquals(500, tradePoint(history, 1).positionAfter());
    }

    @Test
    @DisplayName("分红摊薄口径：分红按到账日计入时点，不回溯冲减更早交易的成本")
    void dividendTimingInDilutedDividend() {
        prefs.saveCostBasis(aliceId, CostBasis.DILUTED_DIVIDEND, CREATED_AT);
        buy("2026-01-10", "10.00", 1000);
        /* 到账日晚于第一笔买入，因此第一笔的成本不应被这笔分红冲减 */
        repo.insertDividend(stockId, "2026-03-01", "2026-03-20", new BigDecimal("1.00"), 1000,
                BigDecimal.ZERO, "年度分红", CREATED_AT);
        buy("2026-05-10", "10.00", 500);

        CostHistoryResponse history = service.costHistory(aliceId, stockId);

        assertEquals(CostBasis.DILUTED_DIVIDEND.code(), history.costBasis());
        assertEquals(0, new BigDecimal("10.00").compareTo(tradePoint(history, 0).costPerShare()));
        assertEquals(0, new BigDecimal("10000.00").compareTo(tradePoint(history, 0).costAmount()));
        /* 第二笔时 1000 元分红已到账：(10000 + 5000 - 1000) / 1500 = 9.3333 */
        assertEquals(0, new BigDecimal("9.3333").compareTo(tradePoint(history, 1).costPerShare()));
        assertEquals(0, new BigDecimal("9.3333").compareTo(lastPoint(history).costPerShare()));
    }

    @Test
    @DisplayName("每股成本差价：首笔为空，后续为与前一笔成本的差值，当前点与最后一笔一致")
    void costDeltaAgainstPreviousPoint() {
        buy("2026-01-05", "5.00", 1000);
        buy("2026-02-05", "6.00", 1000);
        sell("2026-03-05", "8.00", 500);

        CostHistoryResponse history = service.costHistory(aliceId, stockId);

        assertNull(tradePoint(history, 0).costPerShareDelta(), "首笔没有上一次成本");
        assertEquals(0, new BigDecimal("0.5000").compareTo(tradePoint(history, 1).costPerShareDelta()));
        assertEquals(0, BigDecimal.ZERO.compareTo(tradePoint(history, 2).costPerShareDelta()));
        assertEquals(0, BigDecimal.ZERO.compareTo(lastPoint(history).costPerShareDelta()));
        assertEquals(0, new BigDecimal("5.50").compareTo(tradePoint(history, 2).costPerShare()));
    }

    @Test
    @DisplayName("每股成本差价：成本下降为负、清仓点为空，清仓后重新买入首笔为空")
    void costDeltaNegativeAndAfterClear() {
        prefs.saveCostBasis(aliceId, CostBasis.DILUTED, CREATED_AT);
        buy("2026-01-05", "10.00", 1000);
        sell("2026-02-05", "15.00", 500);
        sell("2026-03-05", "15.00", 500);
        buy("2026-04-05", "8.00", 100);

        CostHistoryResponse history = service.costHistory(aliceId, stockId);

        /* 10.00 → 5.00（10000 − 7500 = 2500 / 500） */
        assertEquals(0, new BigDecimal("5.00").compareTo(tradePoint(history, 1).costPerShare()));
        assertEquals(0, new BigDecimal("-5.0000").compareTo(tradePoint(history, 1).costPerShareDelta()));
        /* 清仓无每股成本，差价为空 */
        assertNull(tradePoint(history, 2).costPerShare());
        assertNull(tradePoint(history, 2).costPerShareDelta());
        /* 清仓后重新买入：与前一行为空基准比较，首笔差价为空 */
        assertEquals(0, new BigDecimal("8.00").compareTo(tradePoint(history, 3).costPerShare()));
        assertNull(tradePoint(history, 3).costPerShareDelta());
    }

    @Test
    @DisplayName("清仓后没有每股成本，曲线断开；现价缺失时不画参考线")
    void clearPositionBreaksLine() {
        jdbc.update("UPDATE stocks SET current_price = NULL WHERE id = ?", stockId);
        buy("2026-01-05", "10.00", 100);
        sell("2026-02-05", "12.00", 100);

        CostHistoryResponse history = service.costHistory(aliceId, stockId);

        assertEquals(0, tradePoint(history, 1).positionAfter());
        assertNull(tradePoint(history, 1).costPerShare());
        assertEquals(0, BigDecimal.ZERO.compareTo(tradePoint(history, 1).costAmount()));
        assertEquals(0, new BigDecimal("200.00").compareTo(tradePoint(history, 1).realizedPnl()));
        assertNull(lastPoint(history).costPerShare());
        assertNull(history.currentPrice());
    }

    @Test
    @DisplayName("账户隔离：别人的股票查不到，没有交易的股票只返回当前点")
    void isolateAndEmptyStock() {
        buy("2026-01-05", "10.00", 100);
        assertEquals(404, assertThrows(com.lonelyzd.stockledger.common.ApiException.class,
                () -> service.costHistory(bobId, stockId)).getStatus());

        long emptyStock = repo.insertStock(aliceId, "000001", "平安银行", "A", "CNY",
                new BigDecimal("11.00"), "2026-01-01", null, null, null, null, CREATED_AT);
        CostHistoryResponse history = service.costHistory(aliceId, emptyStock);
        assertEquals(0, history.tradeCount());
        assertEquals(1, history.points().size());
        assertTrue(history.points().get(0).current());
        assertNull(history.points().get(0).costPerShare());
    }
}
