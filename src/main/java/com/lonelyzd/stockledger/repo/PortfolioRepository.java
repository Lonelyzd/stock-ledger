package com.lonelyzd.stockledger.repo;

import com.lonelyzd.stockledger.domain.Dividend;
import com.lonelyzd.stockledger.domain.DividendGoal;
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

/**
 * 所有读写都带 userId：账户之间互相看不到、也改不动对方的数据。
 */
@Repository
public class PortfolioRepository {

    private static final String STOCK_COLUMNS =
            "id, code, name, market, currency, current_price, price_date, note, tags, grp, dps, "
                    + "created_at, stop_profit_price, stop_loss_price, stop_profit_ratio, stop_loss_ratio";
    private static final String TRADE_COLUMNS =
            "t.id, t.stock_id, t.trade_date, t.side, t.price, t.quantity, t.commission, "
                    + "t.stamp_tax, t.other_fee, t.note, t.created_at";
    private static final String DIVIDEND_COLUMNS =
            "d.id, d.stock_id, d.ex_date, d.pay_date, d.per_share, d.quantity, d.tax, d.note, d.created_at";
    /** 交易 / 分红行是否归属于当前账户 */
    private static final String TRADE_OWNED =
            "EXISTS (SELECT 1 FROM stocks WHERE stocks.id = trades.stock_id AND stocks.user_id = ?)";
    private static final String DIVIDEND_OWNED =
            "EXISTS (SELECT 1 FROM stocks WHERE stocks.id = dividends.stock_id AND stocks.user_id = ?)";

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
            rs.getString("tags"),
            rs.getString("grp"),
            decimal(rs, "dps"),
            rs.getString("created_at"),
            decimal(rs, "stop_profit_price"),
            decimal(rs, "stop_loss_price"),
            decimal(rs, "stop_profit_ratio"),
            decimal(rs, "stop_loss_ratio"));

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

    public List<Stock> findAllStocks(long userId) {
        return jdbc.query("SELECT " + STOCK_COLUMNS + " FROM stocks WHERE user_id = ? "
                + "ORDER BY market, code", STOCK_MAPPER, userId);
    }

    public Optional<Stock> findStock(long userId, long id) {
        List<Stock> list = jdbc.query("SELECT " + STOCK_COLUMNS
                + " FROM stocks WHERE id = ? AND user_id = ?", STOCK_MAPPER, id, userId);
        return list.stream().findFirst();
    }

    public Optional<Stock> findStockByCodeAndMarket(long userId, String code, String market) {
        List<Stock> list = jdbc.query("SELECT " + STOCK_COLUMNS
                        + " FROM stocks WHERE user_id = ? AND code = ? AND market = ?",
                STOCK_MAPPER, userId, code, market);
        return list.stream().findFirst();
    }

    /** 兼容旧调用（测试）：不写止盈止损价 */
    public long insertStock(long userId, String code, String name, String market, String currency,
                            BigDecimal currentPrice, String priceDate, String note, String tags,
                            String group, BigDecimal dps, String createdAt) {
        return insertStock(userId, code, name, market, currency, currentPrice, priceDate, note, tags,
                group, dps, createdAt, null, null);
    }

    public long insertStock(long userId, String code, String name, String market, String currency,
                            BigDecimal currentPrice, String priceDate, String note, String tags,
                            String group, BigDecimal dps, String createdAt,
                            BigDecimal stopProfitPrice, BigDecimal stopLossPrice) {
        return insertStock(userId, code, name, market, currency, currentPrice, priceDate, note, tags,
                group, dps, createdAt, stopProfitPrice, stopLossPrice, null, null);
    }

    public long insertStock(long userId, String code, String name, String market, String currency,
                            BigDecimal currentPrice, String priceDate, String note, String tags,
                            String group, BigDecimal dps, String createdAt,
                            BigDecimal stopProfitPrice, BigDecimal stopLossPrice,
                            BigDecimal stopProfitRatio, BigDecimal stopLossRatio) {
        Long id = jdbc.queryForObject(
                "INSERT INTO stocks (user_id, code, name, market, currency, current_price, price_date, "
                        + "note, tags, grp, dps, created_at, stop_profit_price, stop_loss_price, "
                        + "stop_profit_ratio, stop_loss_ratio) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id",
                Long.class, userId, code, name, market, currency, currentPrice, priceDate, note, tags,
                group, dps, createdAt, stopProfitPrice, stopLossPrice, stopProfitRatio, stopLossRatio);
        return id == null ? 0L : id;
    }

    /** 兼容旧调用：不改动止盈止损价 */
    public int updateStock(long userId, long id, String code, String name, String market, String currency,
                           BigDecimal currentPrice, String priceDate, String note, String tags,
                           String group, BigDecimal dps) {
        return jdbc.update(
                "UPDATE stocks SET code = ?, name = ?, market = ?, currency = ?, "
                        + "current_price = ?, price_date = ?, note = ?, tags = ?, grp = ?, dps = ? "
                        + "WHERE id = ? AND user_id = ?",
                code, name, market, currency, currentPrice, priceDate, note, tags, group, dps, id, userId);
    }

    public int updateStock(long userId, long id, String code, String name, String market, String currency,
                           BigDecimal currentPrice, String priceDate, String note, String tags,
                           String group, BigDecimal dps,
                           BigDecimal stopProfitPrice, BigDecimal stopLossPrice) {
        return updateStock(userId, id, code, name, market, currency, currentPrice, priceDate, note, tags,
                group, dps, stopProfitPrice, stopLossPrice, null, null);
    }

    public int updateStock(long userId, long id, String code, String name, String market, String currency,
                           BigDecimal currentPrice, String priceDate, String note, String tags,
                           String group, BigDecimal dps,
                           BigDecimal stopProfitPrice, BigDecimal stopLossPrice,
                           BigDecimal stopProfitRatio, BigDecimal stopLossRatio) {
        return jdbc.update(
                "UPDATE stocks SET code = ?, name = ?, market = ?, currency = ?, "
                        + "current_price = ?, price_date = ?, note = ?, tags = ?, grp = ?, dps = ?, "
                        + "stop_profit_price = ?, stop_loss_price = ?, "
                        + "stop_profit_ratio = ?, stop_loss_ratio = ? "
                        + "WHERE id = ? AND user_id = ?",
                code, name, market, currency, currentPrice, priceDate, note, tags, group, dps,
                stopProfitPrice, stopLossPrice, stopProfitRatio, stopLossRatio, id, userId);
    }

    /** 只改止盈止损价，供持仓列表的快捷设置使用（兼容旧调用：只改固定价） */
    public int updateStockTargets(long userId, long id, BigDecimal stopProfitPrice, BigDecimal stopLossPrice) {
        return updateStockTargets(userId, id, stopProfitPrice, stopLossPrice, null, null);
    }

    /** 只改止盈止损配置（固定价与比例各侧互斥，未用的那项传 null） */
    public int updateStockTargets(long userId, long id, BigDecimal stopProfitPrice, BigDecimal stopLossPrice,
                                  BigDecimal stopProfitRatio, BigDecimal stopLossRatio) {
        return jdbc.update("UPDATE stocks SET stop_profit_price = ?, stop_loss_price = ?, "
                + "stop_profit_ratio = ?, stop_loss_ratio = ? "
                + "WHERE id = ? AND user_id = ?",
                stopProfitPrice, stopLossPrice, stopProfitRatio, stopLossRatio, id, userId);
    }

    /** 只改分组，供持仓列表的快速归类使用 */
    public int updateStockGroup(long userId, long id, String group) {
        return jdbc.update("UPDATE stocks SET grp = ? WHERE id = ? AND user_id = ?", group, id, userId);
    }

    public int updateStockPrice(long userId, long id, BigDecimal price, String priceDate) {
        return jdbc.update("UPDATE stocks SET current_price = ?, price_date = ? "
                + "WHERE id = ? AND user_id = ?", price, priceDate, id, userId);
    }

    public int deleteStock(long userId, long id) {
        return jdbc.update("DELETE FROM stocks WHERE id = ? AND user_id = ?", id, userId);
    }

    // ---------------- trades ----------------

    public List<Trade> findAllTrades(long userId) {
        return jdbc.query("SELECT " + TRADE_COLUMNS
                + " FROM trades t JOIN stocks s ON s.id = t.stock_id"
                + " WHERE s.user_id = ? ORDER BY t.trade_date, t.id", TRADE_MAPPER, userId);
    }

    public List<Trade> findTradesByStock(long userId, long stockId) {
        return jdbc.query("SELECT " + TRADE_COLUMNS
                        + " FROM trades t JOIN stocks s ON s.id = t.stock_id"
                        + " WHERE t.stock_id = ? AND s.user_id = ? ORDER BY t.trade_date, t.id",
                TRADE_MAPPER, stockId, userId);
    }

    public Optional<Trade> findTrade(long userId, long id) {
        List<Trade> list = jdbc.query("SELECT " + TRADE_COLUMNS
                        + " FROM trades t JOIN stocks s ON s.id = t.stock_id"
                        + " WHERE t.id = ? AND s.user_id = ?",
                TRADE_MAPPER, id, userId);
        return list.stream().findFirst();
    }

    public long insertTrade(long stockId, String tradeDate, String side, BigDecimal price, long quantity,
                            BigDecimal commission, BigDecimal stampTax, BigDecimal otherFee,
                            String note, String createdAt) {
        Long id = jdbc.queryForObject(
                "INSERT INTO trades (stock_id, trade_date, side, price, quantity, commission, stamp_tax, "
                        + "other_fee, note, created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id",
                Long.class, stockId, tradeDate, side, price, quantity, commission, stampTax, otherFee,
                note, createdAt);
        return id == null ? 0L : id;
    }

    public int updateTrade(long userId, long id, long stockId, String tradeDate, String side,
                           BigDecimal price, long quantity, BigDecimal commission, BigDecimal stampTax,
                           BigDecimal otherFee, String note) {
        return jdbc.update(
                "UPDATE trades SET stock_id = ?, trade_date = ?, side = ?, price = ?, quantity = ?, "
                        + "commission = ?, stamp_tax = ?, other_fee = ?, note = ? "
                        + "WHERE id = ? AND " + TRADE_OWNED,
                stockId, tradeDate, side, price, quantity, commission, stampTax, otherFee, note, id, userId);
    }

    public int deleteTrade(long userId, long id) {
        return jdbc.update("DELETE FROM trades WHERE id = ? AND " + TRADE_OWNED, id, userId);
    }

    // ---------------- dividends ----------------

    public List<Dividend> findAllDividends(long userId) {
        return jdbc.query("SELECT " + DIVIDEND_COLUMNS
                + " FROM dividends d JOIN stocks s ON s.id = d.stock_id"
                + " WHERE s.user_id = ? ORDER BY d.pay_date, d.id", DIVIDEND_MAPPER, userId);
    }

    public List<Dividend> findDividendsByStock(long userId, long stockId) {
        return jdbc.query("SELECT " + DIVIDEND_COLUMNS
                        + " FROM dividends d JOIN stocks s ON s.id = d.stock_id"
                        + " WHERE d.stock_id = ? AND s.user_id = ? ORDER BY d.pay_date, d.id",
                DIVIDEND_MAPPER, stockId, userId);
    }

    public Optional<Dividend> findDividend(long userId, long id) {
        List<Dividend> list = jdbc.query("SELECT " + DIVIDEND_COLUMNS
                        + " FROM dividends d JOIN stocks s ON s.id = d.stock_id"
                        + " WHERE d.id = ? AND s.user_id = ?",
                DIVIDEND_MAPPER, id, userId);
        return list.stream().findFirst();
    }

    public long insertDividend(long stockId, String exDate, String payDate, BigDecimal perShare,
                               long quantity, BigDecimal tax, String note, String createdAt) {
        Long id = jdbc.queryForObject(
                "INSERT INTO dividends (stock_id, ex_date, pay_date, per_share, quantity, tax, note, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?) RETURNING id",
                Long.class, stockId, exDate, payDate, perShare, quantity, tax, note, createdAt);
        return id == null ? 0L : id;
    }

    public int updateDividend(long userId, long id, long stockId, String exDate, String payDate,
                              BigDecimal perShare, long quantity, BigDecimal tax, String note) {
        return jdbc.update(
                "UPDATE dividends SET stock_id = ?, ex_date = ?, pay_date = ?, per_share = ?, quantity = ?, "
                        + "tax = ?, note = ? WHERE id = ? AND " + DIVIDEND_OWNED,
                stockId, exDate, payDate, perShare, quantity, tax, note, id, userId);
    }

    public int deleteDividend(long userId, long id) {
        return jdbc.update("DELETE FROM dividends WHERE id = ? AND " + DIVIDEND_OWNED, id, userId);
    }

    // ---------------- 分红覆盖目标 ----------------

    private static final RowMapper<DividendGoal> GOAL_MAPPER = (rs, rowNum) -> new DividendGoal(
            rs.getLong("id"),
            rs.getString("name"),
            decimal(rs, "monthly_amount"),
            rs.getInt("sort_order"));

    public List<DividendGoal> findGoals(long userId) {
        return jdbc.query("SELECT id, name, monthly_amount, sort_order FROM dividend_goals "
                + "WHERE user_id = ? ORDER BY sort_order, id", GOAL_MAPPER, userId);
    }

    public long insertGoal(long userId, String name, BigDecimal monthlyAmount, int sortOrder, String createdAt) {
        Long id = jdbc.queryForObject(
                "INSERT INTO dividend_goals (user_id, name, monthly_amount, sort_order, created_at) "
                        + "VALUES (?, ?, ?, ?, ?) RETURNING id",
                Long.class, userId, name, monthlyAmount, sortOrder, createdAt);
        return id == null ? 0L : id;
    }

    public int updateGoal(long userId, long id, String name, BigDecimal monthlyAmount) {
        return jdbc.update("UPDATE dividend_goals SET name = ?, monthly_amount = ? "
                + "WHERE id = ? AND user_id = ?", name, monthlyAmount, id, userId);
    }

    public int deleteGoal(long userId, long id) {
        return jdbc.update("DELETE FROM dividend_goals WHERE id = ? AND user_id = ?", id, userId);
    }
}
