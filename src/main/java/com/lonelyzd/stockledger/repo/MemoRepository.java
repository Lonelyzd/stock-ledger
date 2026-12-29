package com.lonelyzd.stockledger.repo;

import com.lonelyzd.stockledger.domain.Memo;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

/**
 * 备忘录读写。所有语句都带 user_id，账户之间互相看不到、也改不动对方的数据。
 */
@Repository
public class MemoRepository {

    private static final String COLUMNS =
            "id, code, name, market, side, price, quantity, expire_date, status, note, "
                    + "created_at, updated_at, done_at";

    private final JdbcTemplate jdbc;

    public MemoRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static BigDecimal decimal(ResultSet rs, String column) throws SQLException {
        double value = rs.getDouble(column);
        return rs.wasNull() ? null : BigDecimal.valueOf(value);
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static final RowMapper<Memo> MAPPER = (rs, rowNum) -> new Memo(
            rs.getLong("id"),
            rs.getString("code"),
            rs.getString("name"),
            rs.getString("market"),
            rs.getString("side"),
            decimal(rs, "price"),
            nullableLong(rs, "quantity"),
            rs.getString("expire_date"),
            rs.getString("status"),
            rs.getString("note"),
            rs.getString("created_at"),
            rs.getString("updated_at"),
            rs.getString("done_at"));

    /** 全部备忘录：待办在前、已完成 / 已取消在后，同状态内按创建时间倒序。 */
    public List<Memo> findAll(long userId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM memo WHERE user_id = ? "
                + "ORDER BY CASE status WHEN 'pending' THEN 0 ELSE 1 END, "
                + "created_at DESC, id DESC", MAPPER, userId);
    }

    public Optional<Memo> findById(long userId, long id) {
        List<Memo> list = jdbc.query("SELECT " + COLUMNS
                + " FROM memo WHERE id = ? AND user_id = ?", MAPPER, id, userId);
        return list.stream().findFirst();
    }

    public long insert(long userId, Memo memo) {
        Long id = jdbc.queryForObject(
                "INSERT INTO memo (user_id, code, name, market, side, price, quantity, "
                        + "expire_date, status, note, created_at, updated_at, done_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id",
                Long.class,
                userId, memo.code(), memo.name(), memo.market(), memo.side(), memo.price(),
                memo.quantity(), memo.expireDate(), memo.status(), memo.note(),
                memo.createdAt(), memo.updatedAt(), memo.doneAt());
        return id == null ? 0L : id;
    }

    public int update(long userId, long id, Memo memo) {
        return jdbc.update(
                "UPDATE memo SET code = ?, name = ?, market = ?, side = ?, price = ?, "
                        + "quantity = ?, expire_date = ?, status = ?, note = ?, "
                        + "updated_at = ?, done_at = ? WHERE id = ? AND user_id = ?",
                memo.code(), memo.name(), memo.market(), memo.side(), memo.price(),
                memo.quantity(), memo.expireDate(), memo.status(), memo.note(),
                memo.updatedAt(), memo.doneAt(), id, userId);
    }

    /** 只改状态与完成时间（updated_at 同步刷新），不动其它字段。 */
    public int updateStatus(long userId, long id, String status, String doneAt, String updatedAt) {
        return jdbc.update(
                "UPDATE memo SET status = ?, done_at = ?, updated_at = ? "
                        + "WHERE id = ? AND user_id = ?",
                status, doneAt, updatedAt, id, userId);
    }

    public int delete(long userId, long id) {
        return jdbc.update("DELETE FROM memo WHERE id = ? AND user_id = ?", id, userId);
    }
}
