package com.lonelyzd.stockledger.repo;

import com.lonelyzd.stockledger.domain.Dividend;
import com.lonelyzd.stockledger.domain.Stock;
import com.lonelyzd.stockledger.domain.Trade;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

@Repository
public class PortfolioRepository {

    private final JdbcTemplate jdbc;

    public PortfolioRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static BigDecimal decimal(ResultSet rs, String column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : BigDecimal.valueOf(value);
    }

    private static final RowMapper<Stock> STOCK_MAPPER = (rs, rowNum) -> new Stock(
            rs.getLong("id"),
            rs.getString("code"),
            rs.getString("name"),
            rs.getString("market"),
            rs.getString("currency"),
            decimal(rs, "current_price"),
            rs.getString("price_date"),
            rs.getString("note"),
            rs.getString("created_at"));

    private static final RowMapper<Trade> TRADE_MAPPER = (rs, rowNum) -> new Trade(
            rs.getLong("id"),
            rs.getLong("stock_id"),
            rs.getString("trade_date"),
            rs.getString("side"),
            decimal(rs, "price"),
            rs.getLong("quantity"),
            decimal(rs, "commission"),
            decimal(rs, "stamp_tax"),
            decimal(rs, "other_fee"),
            rs.getString("note"),
            rs.getString("created_at"));

    private static final RowMapper<Dividend> DIVIDEND_MAPPER = (rs, rowNum) -> new Dividend(
            rs.getLong("id"),
            rs.getLong("stock_id"),
            rs.getString("ex_date"),
            rs.getString("pay_date"),
            decimal(rs, "per_share"),
            rs.getLong("quantity"),
            decimal(rs, "tax"),
            rs.getString("note"),
            rs.getString("created_at"));

    // ---------------- stocks ----------------

    public List<Stock> findAllStocks() {
        return jdbc.query("SELECT * FROM stocks ORDER BY market, code", STOCK_MAPPER);
    }

    public Optional<Stock> findStock(long id) {
        List<Stock> list = jdbc.query("SELECT * FROM stocks WHERE id = ?", STOCK_MAPPER, id);
        return list.stream().findFirst();
    }

    public Optional<Stock> findStockByCodeAndMarket(String code, String market) {
        List<Stock> list = jdbc.query(
                "SELECT * FROM stocks WHERE code = ? AND market = ?", STOCK_MAPPER, code, market);
        return list.stream().findFirst();
    }

    public long insertStock(String code, String name, String market, String currency,
                            BigDecimal currentPrice, String priceDate, String note, String createdAt) {
        Long id = jdbc.queryForObject(
                "INSERT INTO stocks (code, name, market, currency, current_price, price_date, note, created_at) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?) RETURNING id",
                Long.class, code, name, market, currency, currentPrice, priceDate, note, createdAt);
        return id == null ? 0L : id;
    }

    public int updateStock(long id, String code, String name, String market, String currency,
                           BigDecimal currentPrice, String priceDate, String note) {
        return jdbc.update(
                "UPDATE stocks SET code = ?, name = ?, market = ?, currency = ?, " +
                        "current_price = ?, price_date = ?, note = ? WHERE id = ?",
                code, name, market, currency, currentPrice, priceDate, note, id);
    }

    public int updateStockPrice(long id, BigDecimal price, String priceDate) {
        return jdbc.update("UPDATE stocks SET current_price = ?, price_date = ? WHERE id = ?",
                price, priceDate, id);
    }

    public int deleteStock(long id) {
        return jdbc.update("DELETE FROM stocks WHERE id = ?", id);
    }

    // ---------------- trades ----------------

    public List<Trade> findAllTrades() {
        return jdbc.query("SELECT * FROM trades ORDER BY trade_date, id", TRADE_MAPPER);
    }

    public List<Trade> findTradesByStock(long stockId) {
        return jdbc.query(
                "SELECT * FROM trades WHERE stock_id = ? ORDER BY trade_date, id", TRADE_MAPPER, stockId);
    }

    public Optional<Trade> findTrade(long id) {
        List<Trade> list = jdbc.query("SELECT * FROM trades WHERE id = ?", TRADE_MAPPER, id);
        return list.stream().findFirst();
    }

    public long insertTrade(long stockId, String tradeDate, String side, BigDecimal price, long quantity,
                            BigDecimal commission, BigDecimal stampTax, BigDecimal otherFee,
                            String note, String createdAt) {
        Long id = jdbc.queryForObject(
                "INSERT INTO trades (stock_id, trade_date, side, price, quantity, commission, stamp_tax, " +
                        "other_fee, note, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id",
                Long.class, stockId, tradeDate, side, price, quantity, commission, stampTax, otherFee,
                note, createdAt);
        return id == null ? 0L : id;
    }

    public int updateTrade(long id, long stockId, String tradeDate, String side, BigDecimal price,
                           long quantity, BigDecimal commission, BigDecimal stampTax, BigDecimal otherFee,
                           String note) {
        return jdbc.update(
                "UPDATE trades SET stock_id = ?, trade_date = ?, side = ?, price = ?, quantity = ?, " +
                        "commission = ?, stamp_tax = ?, other_fee = ?, note = ? WHERE id = ?",
                stockId, tradeDate, side, price, quantity, commission, stampTax, otherFee, note, id);
    }

    public int deleteTrade(long id) {
        return jdbc.update("DELETE FROM trades WHERE id = ?", id);
    }

    // ---------------- dividends ----------------

    public List<Dividend> findAllDividends() {
        return jdbc.query("SELECT * FROM dividends ORDER BY pay_date, id", DIVIDEND_MAPPER);
    }

    public List<Dividend> findDividendsByStock(long stockId) {
        return jdbc.query(
                "SELECT * FROM dividends WHERE stock_id = ? ORDER BY pay_date, id", DIVIDEND_MAPPER, stockId);
    }

    public Optional<Dividend> findDividend(long id) {
        List<Dividend> list = jdbc.query("SELECT * FROM dividends WHERE id = ?", DIVIDEND_MAPPER, id);
        return list.stream().findFirst();
    }

    public long insertDividend(long stockId, String exDate, String payDate, BigDecimal perShare,
                               long quantity, BigDecimal tax, String note, String createdAt) {
        Long id = jdbc.queryForObject(
                "INSERT INTO dividends (stock_id, ex_date, pay_date, per_share, quantity, tax, note, created_at) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?) RETURNING id",
                Long.class, stockId, exDate, payDate, perShare, quantity, tax, note, createdAt);
        return id == null ? 0L : id;
    }

    public int updateDividend(long id, long stockId, String exDate, String payDate, BigDecimal perShare,
                              long quantity, BigDecimal tax, String note) {
        return jdbc.update(
                "UPDATE dividends SET stock_id = ?, ex_date = ?, pay_date = ?, per_share = ?, quantity = ?, " +
                        "tax = ?, note = ? WHERE id = ?",
                stockId, exDate, payDate, perShare, quantity, tax, note, id);
    }

    public int deleteDividend(long id) {
        return jdbc.update("DELETE FROM dividends WHERE id = ?", id);
    }
}
