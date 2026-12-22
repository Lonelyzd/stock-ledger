package com.lonelyzd.stockledger.repo;

import com.lonelyzd.stockledger.domain.WishlistItem;
import com.lonelyzd.stockledger.domain.WishlistTargetHistory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

/**
 * 心选（自选列表）读写。所有语句都带 user_id，账户之间互相看不到、也改不动对方的数据。
 * 含目标变更留痕（wishlist_target_history）与全局股息率网格模板（wishlist_yield_grid）。
 */
@Repository
public class WishlistRepository {

    private static final String COLUMNS =
            "id, code, name, market, currency, current_price, price_date, note, grp, dps, "
                    + "target_mode, target_buy_price, target_sell_price, target_buy_yield, "
                    + "target_sell_yield, yield_grid, build_plan, created_at";

    private static final String HISTORY_COLUMNS =
            "id, wishlist_id, mode, target_buy_price, target_sell_price, "
                    + "target_buy_yield, target_sell_yield, dps, note, changed_at";

    private final JdbcTemplate jdbc;

    public WishlistRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static BigDecimal decimal(ResultSet rs, String column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : BigDecimal.valueOf(value);
    }

    private static final RowMapper<WishlistItem> MAPPER = (rs, rowNum) -> new WishlistItem(
            rs.getLong("id"),
            rs.getString("code"),
            rs.getString("name"),
            rs.getString("market"),
            rs.getString("currency"),
            decimal(rs, "current_price"),
            rs.getString("price_date"),
            rs.getString("note"),
            rs.getString("created_at"),
            rs.getString("grp"),
            decimal(rs, "dps"),
            rs.getString("target_mode"),
            decimal(rs, "target_buy_price"),
            decimal(rs, "target_sell_price"),
            decimal(rs, "target_buy_yield"),
            decimal(rs, "target_sell_yield"),
            rs.getString("yield_grid"),
            rs.getString("build_plan"));

    private static final RowMapper<WishlistTargetHistory> HISTORY_MAPPER = (rs, rowNum) ->
            new WishlistTargetHistory(
                    rs.getLong("id"),
                    rs.getLong("wishlist_id"),
                    rs.getString("mode"),
                    decimal(rs, "target_buy_price"),
                    decimal(rs, "target_sell_price"),
                    decimal(rs, "target_buy_yield"),
                    decimal(rs, "target_sell_yield"),
                    decimal(rs, "dps"),
                    rs.getString("note"),
                    rs.getString("changed_at"));

    public List<WishlistItem> findAll(long userId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM wishlist WHERE user_id = ? "
                + "ORDER BY created_at DESC, id DESC", MAPPER, userId);
    }

    public Optional<WishlistItem> findById(long userId, long id) {
        List<WishlistItem> list = jdbc.query("SELECT " + COLUMNS
                + " FROM wishlist WHERE id = ? AND user_id = ?", MAPPER, id, userId);
        return list.stream().findFirst();
    }

    public Optional<WishlistItem> findByCodeAndMarket(long userId, String code, String market) {
        List<WishlistItem> list = jdbc.query("SELECT " + COLUMNS
                        + " FROM wishlist WHERE user_id = ? AND code = ? AND market = ?",
                MAPPER, userId, code, market);
        return list.stream().findFirst();
    }

    public long insert(long userId, WishlistItem item) {
        Long id = jdbc.queryForObject(
                "INSERT INTO wishlist (user_id, code, name, market, currency, current_price, price_date, "
                        + "note, grp, dps, target_mode, target_buy_price, target_sell_price, "
                        + "target_buy_yield, target_sell_yield, yield_grid, created_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id",
                Long.class,
                userId, item.code(), item.name(), item.market(), item.currency(),
                item.currentPrice(), item.priceDate(), item.note(), item.group(), item.dps(),
                item.targetMode(), item.targetBuyPrice(), item.targetSellPrice(),
                item.targetBuyYield(), item.targetSellYield(), item.yieldGrid(), item.createdAt());
        return id == null ? 0L : id;
    }

    public int update(long userId, long id, WishlistItem item) {
        return jdbc.update(
                "UPDATE wishlist SET code = ?, name = ?, market = ?, currency = ?, current_price = ?, "
                        + "price_date = ?, note = ?, grp = ?, dps = ?, target_mode = ?, "
                        + "target_buy_price = ?, target_sell_price = ?, target_buy_yield = ?, "
                        + "target_sell_yield = ? WHERE id = ? AND user_id = ?",
                item.code(), item.name(), item.market(), item.currency(), item.currentPrice(),
                item.priceDate(), item.note(), item.group(), item.dps(), item.targetMode(),
                item.targetBuyPrice(), item.targetSellPrice(), item.targetBuyYield(),
                item.targetSellYield(), id, userId);
    }

    public int updatePrice(long userId, long id, BigDecimal price, String priceDate) {
        return jdbc.update("UPDATE wishlist SET current_price = ?, price_date = ? "
                + "WHERE id = ? AND user_id = ?", price, priceDate, id, userId);
    }

    public int updateGroup(long userId, long id, String group) {
        return jdbc.update("UPDATE wishlist SET grp = ? WHERE id = ? AND user_id = ?",
                group, id, userId);
    }

    /** 整体覆盖目标参数块（含 dps），不触碰其它字段。 */
    public int updateTarget(long userId, long id, WishlistItem item) {
        return jdbc.update(
                "UPDATE wishlist SET dps = ?, target_mode = ?, target_buy_price = ?, "
                        + "target_sell_price = ?, target_buy_yield = ?, target_sell_yield = ? "
                        + "WHERE id = ? AND user_id = ?",
                item.dps(), item.targetMode(), item.targetBuyPrice(), item.targetSellPrice(),
                item.targetBuyYield(), item.targetSellYield(), id, userId);
    }

    /** 单股专属股息率网格；传 null 清空（回到沿用全局模板）。 */
    public int updateYieldGrid(long userId, long id, String yieldGrid) {
        return jdbc.update("UPDATE wishlist SET yield_grid = ? WHERE id = ? AND user_id = ?",
                yieldGrid, id, userId);
    }

    /** 建仓规划整块 JSON；传 null 表示清空规划。 */
    public int updateBuildPlan(long userId, long id, String buildPlan) {
        return jdbc.update("UPDATE wishlist SET build_plan = ? WHERE id = ? AND user_id = ?",
                buildPlan, id, userId);
    }

    public int delete(long userId, long id) {
        return jdbc.update("DELETE FROM wishlist WHERE id = ? AND user_id = ?", id, userId);
    }

    // ---------------- 目标变更留痕 ----------------

    public long insertHistory(long userId, long wishlistId, String mode, BigDecimal buyPrice,
                              BigDecimal sellPrice, BigDecimal buyYield, BigDecimal sellYield,
                              BigDecimal dps, String note, String changedAt) {
        Long id = jdbc.queryForObject(
                "INSERT INTO wishlist_target_history (user_id, wishlist_id, mode, target_buy_price, "
                        + "target_sell_price, target_buy_yield, target_sell_yield, dps, note, changed_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id",
                Long.class, userId, wishlistId, mode, buyPrice, sellPrice, buyYield, sellYield,
                dps, note, changedAt);
        return id == null ? 0L : id;
    }

    public List<WishlistTargetHistory> findHistory(long userId, long wishlistId) {
        return jdbc.query("SELECT " + HISTORY_COLUMNS
                + " FROM wishlist_target_history WHERE user_id = ? AND wishlist_id = ? "
                + "ORDER BY id DESC", HISTORY_MAPPER, userId, wishlistId);
    }

    // ---------------- 全局股息率网格模板 ----------------

    public Optional<String> findGridTiers(long userId) {
        List<String> list = jdbc.query("SELECT tiers FROM wishlist_yield_grid WHERE user_id = ?",
                (rs, rowNum) -> rs.getString("tiers"), userId);
        return list.stream().findFirst();
    }

    public int saveGridTiers(long userId, String tiersJson, String updatedAt) {
        return jdbc.update(
                "INSERT INTO wishlist_yield_grid (user_id, tiers, updated_at) VALUES (?, ?, ?) "
                        + "ON CONFLICT(user_id) DO UPDATE SET tiers = excluded.tiers, "
                        + "updated_at = excluded.updated_at",
                userId, tiersJson, updatedAt);
    }

    /** 清空全局模板（回到内置默认档位）。 */
    public int deleteGridTiers(long userId) {
        return jdbc.update("DELETE FROM wishlist_yield_grid WHERE user_id = ?", userId);
    }
}
