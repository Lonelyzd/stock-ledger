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

    private static final RowMapper<UserSettings> MAPPER = (rs, rowNum) -> new UserSettings(
            rs.getLong("user_id"),
            rs.getBigDecimal("buy_commission_rate"),
            rs.getBigDecimal("sell_commission_rate"),
            rs.getBigDecimal("stamp_tax_rate"),
            rs.getBigDecimal("transfer_fee_rate"),
            rs.getBigDecimal("min_commission"),
            rs.getInt("auto_fee") != 0);

    public Optional<UserSettings> findByUserId(long userId) {
        List<UserSettings> list = jdbc.query(
                "SELECT user_id, buy_commission_rate, sell_commission_rate, stamp_tax_rate, "
                        + "transfer_fee_rate, min_commission, auto_fee FROM user_settings WHERE user_id = ?",
                MAPPER, userId);
        return list.stream().findFirst();
    }

    /** SQLite 3.24+ 支持 UPSERT，直接以 user_id 为主键覆盖。 */
    public void upsert(long userId, BigDecimal buyRate, BigDecimal sellRate, BigDecimal stampTaxRate,
                       BigDecimal transferFeeRate, BigDecimal minCommission, boolean autoFee, String updatedAt) {
        jdbc.update("INSERT INTO user_settings (user_id, buy_commission_rate, sell_commission_rate, "
                        + "stamp_tax_rate, transfer_fee_rate, min_commission, auto_fee, updated_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?) "
                        + "ON CONFLICT(user_id) DO UPDATE SET "
                        + "buy_commission_rate = excluded.buy_commission_rate, "
                        + "sell_commission_rate = excluded.sell_commission_rate, "
                        + "stamp_tax_rate = excluded.stamp_tax_rate, "
                        + "transfer_fee_rate = excluded.transfer_fee_rate, "
                        + "min_commission = excluded.min_commission, "
                        + "auto_fee = excluded.auto_fee, "
                        + "updated_at = excluded.updated_at",
                userId, buyRate, sellRate, stampTaxRate, transferFeeRate, minCommission,
                autoFee ? 1 : 0, updatedAt);
    }
}
