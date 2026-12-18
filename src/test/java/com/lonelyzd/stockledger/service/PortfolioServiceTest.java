package com.lonelyzd.stockledger.service;

import com.lonelyzd.stockledger.domain.CostBasis;
import com.lonelyzd.stockledger.domain.Dividend;
import com.lonelyzd.stockledger.domain.Stock;
import com.lonelyzd.stockledger.domain.Trade;
import com.lonelyzd.stockledger.dto.PortfolioResponse;
import com.lonelyzd.stockledger.dto.StockMetrics;
import com.lonelyzd.stockledger.dto.Quote;
import com.lonelyzd.stockledger.repo.PortfolioRepository;
import com.lonelyzd.stockledger.repo.UserPrefsRepository;
import com.lonelyzd.stockledger.repo.UserSettingsRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 只验证收益计算口径，仓储层用 mock 顶替。
 */
class PortfolioServiceTest {

    private static final long USER = 7L;

    private final PortfolioRepository repo = mock(PortfolioRepository.class);
    /** 行情服务在单测里固定返回空，避免用例依赖外网。 */
    private final QuoteService quotes = new QuoteService(new com.fasterxml.jackson.databind.ObjectMapper()) {
        @Override
        public Optional<Quote> quote(String code, String market) {
            return Optional.empty();
        }

        @Override
        public Map<Long, Quote> fetch(List<Stock> stocks) {
            return Map.of();
        }
    };
    private final UserSettingsRepository settingsRepo = mock(UserSettingsRepository.class);
    /** 费率设置默认走服务端默认值（未配置过），单测不落库；JdbcTemplate 仅用于查询持仓市场，mock 即可。 */
    private final FeeSettingsService feeSettings =
            new FeeSettingsService(mock(org.springframework.jdbc.core.JdbcTemplate.class), settingsRepo);
    /** 成本口径默认加权平均；摊薄相关用例在方法内改成对应口径。 */
    private final UserPrefsRepository prefs = mock(UserPrefsRepository.class);
    private final PortfolioService service = new PortfolioService(repo, quotes, feeSettings, prefs);

    {
        when(prefs.costBasis(USER)).thenReturn(CostBasis.AVERAGE);
    }

    private static Stock stock(BigDecimal currentPrice) {
        return new Stock(1L, "600519", "贵州茅台", "A股", "CNY", currentPrice,
                currentPrice == null ? null : "2026-12-17", null, "白酒,核心", null, null,
                "2026-01-01 09:00:00");
    }

    private static Trade trade(long id, String side, String price, long quantity,
                               String commission, String stampTax) {
        return new Trade(id, 1L, "2026-01-06", side, new BigDecimal(price), quantity,
                new BigDecimal(commission), new BigDecimal(stampTax), BigDecimal.ZERO,
                null, "2026-01-06 10:00:00");
    }

    private StockMetrics single(Stock stock, List<Trade> trades, List<Dividend> dividends) {
        when(repo.findAllStocks(USER)).thenReturn(List.of(stock));
        when(repo.findAllTrades(USER)).thenReturn(trades);
        when(repo.findAllDividends(USER)).thenReturn(dividends);
        PortfolioResponse response = service.buildPortfolio(USER);
        assertEquals(1, response.stocks().size());
        return response.stocks().get(0);
    }

    @Test
    @DisplayName("移动加权平均成本：两笔买入 + 部分卖出 + 分红")
    void weightedAverageCostWithPartialSell() {
        List<Trade> trades = List.of(
                trade(1, "buy", "10", 100, "5", "0"),
                trade(2, "buy", "12", 100, "5", "0"),
                trade(3, "sell", "14", 100, "5", "2"));
        List<Dividend> dividends = List.of(new Dividend(1L, 1L, "2026-06-01", "2026-06-10",
                new BigDecimal("0.5"), 200, new BigDecimal("10"), null, "2026-06-10 09:00:00"));

        StockMetrics m = single(stock(new BigDecimal("13")), trades, dividends);

        assertEquals(100, m.quantity());
        assertEquals(new BigDecimal("11.0500"), m.avgCost());
        assertEquals(new BigDecimal("1105.00"), m.costAmount());
        assertEquals(new BigDecimal("1300.00"), m.marketValue());
        assertEquals(new BigDecimal("195.00"), m.unrealizedPnl());
        assertEquals(new BigDecimal("288.00"), m.realizedPnl());
        assertEquals(new BigDecimal("100.00"), m.dividendGross());
        assertEquals(new BigDecimal("10.00"), m.dividendTax());
        assertEquals(new BigDecimal("90.00"), m.dividendNet());
        assertEquals(new BigDecimal("573.00"), m.totalPnl());
        assertEquals(new BigDecimal("2210.00"), m.buyCash());
        assertEquals(new BigDecimal("0.259276"), m.returnRate());
        assertEquals(3, m.tradeCount());
        assertEquals(1, m.dividendCount());
        assertFalse(m.priceMissing());
        assertTrue(m.hasOpenPosition());
    }

    @Test
    @DisplayName("未填现价时市值按成本计，浮动盈亏为 0")
    void missingPriceFallsBackToCost() {
        StockMetrics m = single(stock(null), List.of(trade(1, "buy", "20", 10, "1", "0")), List.of());

        assertTrue(m.priceMissing());
        assertEquals(new BigDecimal("201.00"), m.costAmount());
        assertEquals(new BigDecimal("201.00"), m.marketValue());
        assertEquals(new BigDecimal("0.00"), m.unrealizedPnl());
        assertEquals(new BigDecimal("0.00"), m.totalPnl());
        assertEquals(new BigDecimal("0.000000"), m.returnRate());
    }

    @Test
    @DisplayName("全部卖出后持仓与成本归零，盈亏全部转为已实现")
    void closedPositionResetsCost() {
        List<Trade> trades = List.of(
                trade(1, "buy", "5", 100, "0", "0"),
                trade(2, "sell", "6", 100, "0", "0"));

        StockMetrics m = single(stock(new BigDecimal("6")), trades, List.of());

        assertEquals(0, m.quantity());
        assertNull(m.avgCost());
        assertEquals(new BigDecimal("0.00"), m.costAmount());
        assertEquals(new BigDecimal("0.00"), m.marketValue());
        assertEquals(new BigDecimal("100.00"), m.realizedPnl());
        assertEquals(new BigDecimal("100.00"), m.totalPnl());
        assertFalse(m.hasOpenPosition());
    }

    @Test
    @DisplayName("汇总按币种分组，不做汇率折算")
    void summaryGroupsByCurrency() {
        Stock cny = new Stock(1L, "600519", "贵州茅台", "A股", "CNY", new BigDecimal("13"),
                "2026-12-17", null, null, null, null, null);
        Stock usd = new Stock(2L, "AAPL", "Apple", "美股", "USD", new BigDecimal("200"),
                "2026-12-17", null, null, null, null, null);
        Trade buyCny = new Trade(1L, 1L, "2026-01-06", "buy", new BigDecimal("10"), 100,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null, null);
        Trade buyUsd = new Trade(2L, 2L, "2026-01-06", "buy", new BigDecimal("150"), 10,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, null, null);

        when(repo.findAllStocks(USER)).thenReturn(List.of(cny, usd));
        when(repo.findAllTrades(USER)).thenReturn(List.of(buyCny, buyUsd));
        when(repo.findAllDividends(USER)).thenReturn(List.of());

        PortfolioResponse response = service.buildPortfolio(USER);

        assertEquals(2, response.summary().size());
        assertEquals("CNY", response.summary().get(0).currency());
        assertEquals(new BigDecimal("1300.00"), response.summary().get(0).marketValue());
        assertEquals("USD", response.summary().get(1).currency());
        assertEquals(new BigDecimal("2000.00"), response.summary().get(1).marketValue());
        assertEquals(2, response.summary().get(0).stockCount() + response.summary().get(1).stockCount());
    }

    @Test
    @DisplayName("摊薄成本：卖出收入冲减剩余成本，持仓期间不结算已实现盈亏")
    void dilutedCostOffsetsSellProceeds() {
        when(prefs.costBasis(USER)).thenReturn(CostBasis.DILUTED);
        List<Trade> trades = List.of(
                trade(1, "buy", "5", 1000, "0", "0"),
                trade(2, "sell", "8", 500, "0", "0"));

        StockMetrics m = single(stock(new BigDecimal("8")), trades, List.of());

        assertEquals(500, m.quantity());
        /* 5000 - 4000 = 1000，摊薄成本 2.00/股 */
        assertEquals(new BigDecimal("1000.00"), m.costAmount());
        assertEquals(new BigDecimal("2.0000"), m.avgCost());
        assertEquals(new BigDecimal("4000.00"), m.marketValue());
        assertEquals(new BigDecimal("3000.00"), m.unrealizedPnl());
        assertEquals(new BigDecimal("0.00"), m.realizedPnl());
        assertEquals(new BigDecimal("3000.00"), m.totalPnl());
    }

    @Test
    @DisplayName("分红摊薄：卖出收入 + 累计分红净额一起冲减成本")
    void dividendDilutionAlsoOffsetsDividends() {
        when(prefs.costBasis(USER)).thenReturn(CostBasis.DILUTED_DIVIDEND);
        List<Trade> trades = List.of(
                trade(1, "buy", "5", 1000, "0", "0"),
                trade(2, "sell", "8", 500, "0", "0"));
        List<Dividend> dividends = List.of(new Dividend(1L, 1L, "2026-06-01", "2026-06-10",
                new BigDecimal("0.5"), 500, new BigDecimal("0"), null, "2026-06-10 09:00:00"));

        StockMetrics m = single(stock(new BigDecimal("8")), trades, dividends);

        assertEquals(500, m.quantity());
        /* 5000 - 4000 - 250 = 750，摊薄成本 1.50/股 */
        assertEquals(new BigDecimal("750.00"), m.costAmount());
        assertEquals(new BigDecimal("1.5000"), m.avgCost());
        assertEquals(new BigDecimal("250.00"), m.dividendNet());
        /* 分红已进成本，合计盈亏不再重复加分红 */
        assertEquals(new BigDecimal("3250.00"), m.totalPnl());
        assertEquals(new BigDecimal("0.00"), m.realizedPnl());
    }

    @Test
    @DisplayName("摊薄口径清仓后剩余负成本转为已实现盈亏")
    void dilutedCloseMovesNegativeCostToRealized() {
        when(prefs.costBasis(USER)).thenReturn(CostBasis.DILUTED);
        List<Trade> trades = List.of(
                trade(1, "buy", "5", 1000, "0", "0"),
                trade(2, "sell", "8", 500, "0", "0"),
                trade(3, "sell", "8", 500, "0", "0"));

        StockMetrics m = single(stock(new BigDecimal("8")), trades, List.of());

        assertEquals(0, m.quantity());
        assertEquals(new BigDecimal("0.00"), m.costAmount());
        assertEquals(new BigDecimal("3000.00"), m.realizedPnl());
        assertEquals(new BigDecimal("3000.00"), m.totalPnl());
    }
}
