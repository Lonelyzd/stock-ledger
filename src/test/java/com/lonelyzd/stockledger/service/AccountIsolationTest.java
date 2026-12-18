package com.lonelyzd.stockledger.service;

import com.lonelyzd.stockledger.common.ApiException;
import com.lonelyzd.stockledger.domain.Stock;
import com.lonelyzd.stockledger.domain.User;
import com.lonelyzd.stockledger.dto.Quote;
import com.lonelyzd.stockledger.dto.PortfolioResponse;
import com.lonelyzd.stockledger.dto.StockRequest;
import com.lonelyzd.stockledger.dto.TradeRequest;
import com.lonelyzd.stockledger.repo.PortfolioRepository;
import com.lonelyzd.stockledger.repo.UserRepository;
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
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 账户体系与数据隔离的集成测试：真实 SQLite 内存库 + 真实 SQL，不依赖 Mockito。
 */
class AccountIsolationTest {

    private AuthService auth;
    private PortfolioService portfolio;

    @BeforeEach
    void setUp() throws Exception {
        SQLiteDataSource sqlite = new SQLiteDataSource();
        sqlite.setUrl("jdbc:sqlite::memory:");
        Connection conn = sqlite.getConnection();
        try (Statement st = conn.createStatement()) {
            st.execute("PRAGMA foreign_keys = ON");
        }
        ScriptUtils.executeSqlScript(conn, new ClassPathResource("schema.sql"));

        JdbcTemplate jdbc = new JdbcTemplate(new SingleConnectionDataSource(conn, true));
        UserRepository users = new UserRepository(jdbc);
        this.auth = new AuthService(users);
        this.portfolio = new PortfolioService(new PortfolioRepository(jdbc), offlineQuotes(),
                new FeeSettingsService(jdbc, new UserSettingsRepository(jdbc)),
                new com.lonelyzd.stockledger.repo.UserPrefsRepository(jdbc));
    }

    /** 集成测试不联外网：行情一律取不到，验证降级后仍能正常记账。 */
    private static QuoteService offlineQuotes() {
        return new QuoteService(new com.fasterxml.jackson.databind.ObjectMapper()) {
            @Override
            public Optional<Quote> quote(String code, String market) {
                return Optional.empty();
            }

            @Override
            public Map<Long, Quote> fetch(List<Stock> stocks) {
                return Map.of();
            }
        };
    }

    private static StockRequest stock(String code) {
        return new StockRequest(code, "测试股票" + code, "A股", "CNY",
                new BigDecimal("1700.00"), "2026-12-17", null, List.of("白酒", "核心"), null, null);
    }

    private static TradeRequest buy(long stockId, String price, long quantity) {
        return new TradeRequest(stockId, "buy", "2026-12-17", new BigDecimal(price), quantity,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null);
    }

    @Test
    @DisplayName("注册后可以登录，密码错误被拒绝")
    void registerThenLogin() {
        User alice = auth.register("alice", "secret123");
        assertNotNull(alice);
        assertEquals("alice", auth.login("alice", "secret123").username());

        ApiException wrong = assertThrows(ApiException.class, () -> auth.login("alice", "bad-password"));
        assertEquals(401, wrong.getStatus());
    }

    @Test
    @DisplayName("用户名大小写不敏感且不可重复")
    void usernameIsCaseInsensitive() {
        auth.register("alice", "secret123");
        ApiException dup = assertThrows(ApiException.class, () -> auth.register("ALICE", "secret123"));
        assertEquals(409, dup.getStatus());
        // 大小写不影响登录
        assertNotNull(auth.login("Alice", "secret123"));
    }

    @Test
    @DisplayName("注册参数校验：用户名格式与密码长度")
    void registerValidation() {
        assertEquals(400, assertThrows(ApiException.class, () -> auth.register("ab", "secret123")).getStatus());
        assertEquals(400, assertThrows(ApiException.class, () -> auth.register("alice!", "secret123")).getStatus());
        assertEquals(400, assertThrows(ApiException.class, () -> auth.register("alice", "123")).getStatus());
    }

    @Test
    @DisplayName("两个账户可以持有同一只股票，且持仓互不可见")
    void portfoliosAreIsolated() {
        User alice = auth.register("alice", "secret123");
        User bob = auth.register("bob", "secret123");

        long aliceStock = portfolio.createStock(alice.id(), stock("600519"));
        long bobStock = portfolio.createStock(bob.id(), stock("600519"));
        assertTrue(aliceStock > 0 && bobStock > 0 && aliceStock != bobStock);

        portfolio.createTrade(alice.id(), buy(aliceStock, "1600.00", 100));

        PortfolioResponse aliceView = portfolio.buildPortfolio(alice.id());
        PortfolioResponse bobView = portfolio.buildPortfolio(bob.id());

        assertEquals(1, aliceView.stocks().size());
        assertEquals(1, aliceView.trades().size());
        assertEquals(aliceStock, aliceView.stocks().get(0).id());
        assertEquals(100, aliceView.stocks().get(0).quantity());

        assertEquals(1, bobView.stocks().size());
        assertEquals(0, bobView.trades().size());
        assertEquals(bobStock, bobView.stocks().get(0).id());
        assertEquals(0, bobView.stocks().get(0).quantity());
    }

    @Test
    @DisplayName("跨账户读取、修改、删除别人的数据一律 404")
    void crossAccountAccessDenied() {
        User alice = auth.register("alice", "secret123");
        User bob = auth.register("bob", "secret123");

        long aliceStock = portfolio.createStock(alice.id(), stock("600519"));
        long aliceTrade = portfolio.createTrade(alice.id(), buy(aliceStock, "1600.00", 100));

        // bob 看不到 alice 的股票：删除、改价都失败
        assertEquals(404, assertThrows(ApiException.class,
                () -> portfolio.deleteStock(bob.id(), aliceStock)).getStatus());
        // bob 拿 alice 的股票 id 记交易也失败
        assertEquals(404, assertThrows(ApiException.class,
                () -> portfolio.createTrade(bob.id(), buy(aliceStock, "1500.00", 10))).getStatus());
        // bob 删 alice 的交易失败
        assertEquals(404, assertThrows(ApiException.class,
                () -> portfolio.deleteTrade(bob.id(), aliceTrade)).getStatus());

        // alice 的数据完好
        PortfolioResponse aliceView = portfolio.buildPortfolio(alice.id());
        assertEquals(1, aliceView.stocks().size());
        assertEquals(1, aliceView.trades().size());
    }

    @Test
    @DisplayName("同一账户内重复登记同一股票会被拒绝")
    void duplicateStockWithinAccount() {
        User alice = auth.register("alice", "secret123");
        portfolio.createStock(alice.id(), stock("600519"));
        assertThrows(ApiException.class, () -> portfolio.createStock(alice.id(), stock("600519")));
    }

    @Test
    @DisplayName("导出只包含当前账户的数据")
    void exportIsScopedToAccount() {
        User alice = auth.register("alice", "secret123");
        User bob = auth.register("bob", "secret123");
        long aliceStock = portfolio.createStock(alice.id(), stock("600519"));
        portfolio.createTrade(alice.id(), buy(aliceStock, "1600.00", 100));
        portfolio.createStock(bob.id(), stock("000001"));

        assertEquals(1, portfolio.exportPayload(alice.id()).stocks().size());
        assertEquals(1, portfolio.exportPayload(bob.id()).stocks().size());
        assertEquals("600519", portfolio.exportPayload(alice.id()).stocks().get(0).code());
        assertEquals("000001", portfolio.exportPayload(bob.id()).stocks().get(0).code());
    }
}
