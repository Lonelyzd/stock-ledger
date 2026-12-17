package com.lonelyzd.stockledger.repo;

import com.lonelyzd.stockledger.domain.UserSettings;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

@Repository
public class UserSettingsRepository {

    private final JdbcTemplate jdbc;

    public UserSettingsRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static final String COLUMNS = "user_id, market, buy_commission_rate, sell_commission_rate, "
            + "stamp_tax_rate, transfer_fee_rate, min_commission, auto_fee";

    private static final RowMapper<UserSettings> MAPPER = (rs, rowNum) -> new UserSettings(
            rs.getLong("user_id"),
            rs.getString("market"),
            rs.getBigDecimal("buy_commission_rate"),
            rs.getBigDecimal("sell_commission_rate"),
            rs.getBigDecimal("stamp_tax_rate"),
            rs.getBigDecimal("transfer_fee_rate"),
            rs.getBigDecimal("min_commission"),
            rs.getInt("auto_fee") != 0);

    /** 读取某用户在指定市场的费率；市场由调用方归一化后传入。 */
    public Optional<UserSettings> findByUserId(long userId, String market) {
        List<UserSettings> list = jdbc.query(
                "SELECT " + COLUMNS + " FROM user_settings WHERE user_id = ? AND market = ?",
                MAPPER, userId, market);
        return list.stream().findFirst();
    }

    /** 读取某用户已在各市场配置过的费率，用于 GET 时按市场分组返回。 */
    public List<UserSettings> findByUserId(long userId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM user_settings WHERE user_id = ? ORDER BY market",
                MAPPER, userId);
    }

    /** SQLite 3.24+ 支持 UPSERT，以 (user_id, market) 唯一键覆盖，同一市场不会产生重复行。 */
    public void upsert(long userId, String market, BigDecimal buyRate, BigDecimal sellRate,
                       BigDecimal stampTaxRate, BigDecimal transferFeeRate, BigDecimal minCommission,
                       boolean autoFee, String updatedAt) {
        jdbc.update("INSERT INTO user_settings (user_id, market, buy_commission_rate, sell_commission_rate, "
                        + "stamp_tax_rate, transfer_fee_rate, min_commission, auto_fee, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) "
                        + "ON CONFLICT(user_id, market) DO UPDATE SET "
                        + "buy_commission_rate = excluded.buy_commission_rate, "
                        + "sell_commission_rate = excluded.sell_commission_rate, "
                        + "stamp_tax_rate = excluded.stamp_tax_rate, "
                        + "transfer_fee_rate = excluded.transfer_fee_rate, "
                        + "min_commission = excluded.min_commission, "
                        + "auto_fee = excluded.auto_fee, "
                        + "updated_at = excluded.updated_at",
                userId, market, buyRate, sellRate, stampTaxRate, transferFeeRate, minCommission,
                autoFee ? 1 : 0, updatedAt);
    }
}
