package com.lonelyzd.stockledger.db;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * 从「无账户」的单用户版本平滑升级到「多账户」版本。
 * <p>
 * schema.sql 用的是 CREATE TABLE IF NOT EXISTS，对已存在的旧表不会生效，
 * 所以旧库需要在这里重建 stocks 表：新增 user_id，唯一约束从 (code, market)
 * 改为 (user_id, code, market)。旧数据 user_id 留空，由第一个注册的账户认领。
 * 整个过程幂等，新库直接跳过。
 */
@Component
public class SchemaMigration implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(SchemaMigration.class);

    private final DataSource dataSource;

    public SchemaMigration(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void run(ApplicationArguments args) {
        try (Connection conn = dataSource.getConnection()) {
            if (!hasColumn(conn, "stocks", "user_id")) {
                rebuildStocksTable(conn);
                log.info("数据库升级完成：stocks 表已加入 user_id，唯一约束改为 (user_id, code, market)");
            }
            ensureUserIndex(conn);
            // 16 版新增的标签列，旧库用 ALTER 增量补上，无需重建表
            if (!hasColumn(conn, "stocks", "tags")) {
                try (Statement st = conn.createStatement()) {
                    st.execute("ALTER TABLE stocks ADD COLUMN tags TEXT");
                }
                log.info("数据库升级完成：stocks 表已加入 tags 列");
            }
            // 持仓分组与预估每股分红：都是可空列，旧库直接 ALTER 补上
            if (!hasColumn(conn, "stocks", "grp")) {
                try (Statement st = conn.createStatement()) {
                    st.execute("ALTER TABLE stocks ADD COLUMN grp TEXT");
                }
                log.info("数据库升级完成：stocks 表已加入 grp 列（持仓分组）");
            }
            if (!hasColumn(conn, "stocks", "dps")) {
                try (Statement st = conn.createStatement()) {
                    st.execute("ALTER TABLE stocks ADD COLUMN dps REAL");
                }
                log.info("数据库升级完成：stocks 表已加入 dps 列（预估每股年度分红）");
            }
            // 费率按市场拆分：旧库 user_settings 以 user_id 为主键，一个用户只能存一套费率，
            // 无法容纳多个市场，必须重建表。旧数据统一归入默认市场「A股」。
            if (hasTable(conn, "user_settings") && !hasColumn(conn, "user_settings", "market")) {
                rebuildUserSettingsTable(conn);
                log.info("数据库升级完成：user_settings 表已加入 market 列，唯一约束改为 (user_id, market)，旧数据归入 A股");
            }
        } catch (SQLException ex) {
            log.error("数据库升级失败，请备份 data 目录后手动处理", ex);
        }
    }

    private void rebuildStocksTable(Connection conn) throws SQLException {
        boolean autoCommit = conn.getAutoCommit();
        conn.setAutoCommit(true);
        try (Statement st = conn.createStatement()) {
            // 关键：关掉外键，否则 DROP TABLE stocks 会级联删掉 trades / dividends
            st.execute("PRAGMA foreign_keys = OFF");
        }
        try (Statement st = conn.createStatement()) {
            st.execute("CREATE TABLE stocks_migrated ("
                    + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "user_id INTEGER REFERENCES users(id) ON DELETE CASCADE,"
                    + "code TEXT NOT NULL,"
                    + "name TEXT NOT NULL,"
                    + "market TEXT NOT NULL DEFAULT 'A股',"
                    + "currency TEXT NOT NULL DEFAULT 'CNY',"
                    + "current_price REAL,"
                    + "price_date TEXT,"
                    + "note TEXT,"
                    + "grp TEXT,"
                    + "dps REAL,"
                    + "created_at TEXT NOT NULL,"
                    + "UNIQUE (user_id, code, market))");
            st.execute("INSERT INTO stocks_migrated "
                    + "(id, user_id, code, name, market, currency, current_price, price_date, note, created_at) "
                    + "SELECT id, NULL, code, name, market, currency, current_price, price_date, note, created_at "
                    + "FROM stocks");
            st.execute("DROP TABLE stocks");
            st.execute("ALTER TABLE stocks_migrated RENAME TO stocks");
            st.execute("CREATE INDEX IF NOT EXISTS idx_stocks_user ON stocks(user_id)");
        } finally {
            try (Statement st = conn.createStatement()) {
                st.execute("PRAGMA foreign_keys = ON");
            }
            conn.setAutoCommit(autoCommit);
        }
    }

    private void ensureUserIndex(Connection conn) throws SQLException {
        try (Statement st = conn.createStatement()) {
            st.execute("CREATE INDEX IF NOT EXISTS idx_stocks_user ON stocks(user_id)");
        }
    }

    /**
     * 重建 user_settings：从「每用户一条」升级为「每用户每市场一条」。
     * 旧表 user_id 是主键，无法直接加 UNIQUE(user_id, market)，因此走 建新表 → 拷数据 → 换名。
     * 该表没有被其它表外键引用，重建不会影响 stocks / trades / dividends。
     */
    private void rebuildUserSettingsTable(Connection conn) throws SQLException {
        boolean autoCommit = conn.getAutoCommit();
        conn.setAutoCommit(true);
        try (Statement st = conn.createStatement()) {
            st.execute("PRAGMA foreign_keys = OFF");
        }
        try (Statement st = conn.createStatement()) {
            st.execute("CREATE TABLE user_settings_migrated ("
                    + "user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,"
                    + "market TEXT NOT NULL DEFAULT 'A股',"
                    + "buy_commission_rate REAL NOT NULL DEFAULT 0.025,"
                    + "sell_commission_rate REAL NOT NULL DEFAULT 0.025,"
                    + "stamp_tax_rate REAL NOT NULL DEFAULT 0.05,"
                    + "transfer_fee_rate REAL NOT NULL DEFAULT 0.001,"
                    + "min_commission REAL NOT NULL DEFAULT 5,"
                    + "auto_fee INTEGER NOT NULL DEFAULT 1,"
                    + "updated_at TEXT NOT NULL,"
                    + "UNIQUE (user_id, market))");
            st.execute("INSERT INTO user_settings_migrated "
                    + "(user_id, market, buy_commission_rate, sell_commission_rate, stamp_tax_rate, "
                    + "transfer_fee_rate, min_commission, auto_fee, updated_at) "
                    + "SELECT user_id, 'A股', buy_commission_rate, sell_commission_rate, stamp_tax_rate, "
                    + "transfer_fee_rate, min_commission, auto_fee, updated_at FROM user_settings");
            st.execute("DROP TABLE user_settings");
            st.execute("ALTER TABLE user_settings_migrated RENAME TO user_settings");
        } finally {
            try (Statement st = conn.createStatement()) {
                st.execute("PRAGMA foreign_keys = ON");
            }
            conn.setAutoCommit(autoCommit);
        }
    }

    private static boolean hasTable(Connection conn, String table) throws SQLException {
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT name FROM sqlite_master WHERE type = 'table' AND name = '" + table + "'")) {
            return rs.next();
        }
    }

    private static boolean hasColumn(Connection conn, String table, String column) throws SQLException {
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("PRAGMA table_info(" + table + ")")) {
            while (rs.next()) {
                if (column.equalsIgnoreCase(rs.getString("name"))) {
                    return true;
                }
            }
        }
        return false;
    }
}
