package com.lonelyzd.stockledger.repo;

import com.lonelyzd.stockledger.domain.User;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public class UserRepository {

    private final JdbcTemplate jdbc;

    public UserRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    private static final RowMapper<User> USER_MAPPER = (rs, rowNum) -> new User(
            rs.getLong("id"),
            rs.getString("username"),
            rs.getString("created_at"));

    public Optional<User> findById(long id) {
        List<User> list = jdbc.query(
                "SELECT id, username, created_at FROM users WHERE id = ?", USER_MAPPER, id);
        return list.stream().findFirst();
    }

    /** username 列带 COLLATE NOCASE，等值比较天然大小写不敏感。 */
    public Optional<User> findByUsername(String username) {
        List<User> list = jdbc.query(
                "SELECT id, username, created_at FROM users WHERE username = ?", USER_MAPPER, username);
        return list.stream().findFirst();
    }

    public String findPasswordHash(long userId) {
        List<String> list = jdbc.queryForList(
                "SELECT password_hash FROM users WHERE id = ?", String.class, userId);
        return list.stream().findFirst().orElse(null);
    }

    public long insert(String username, String passwordHash, String createdAt) {
        Long id = jdbc.queryForObject(
                "INSERT INTO users (username, password_hash, created_at) VALUES (?, ?, ?) RETURNING id",
                Long.class, username, passwordHash, createdAt);
        return id == null ? 0L : id;
    }

    /**
     * 单用户升级场景：把旧版本遗留的、未归属任何账户的股票认领给该用户。
     */
    public int claimOrphanStocks(long userId) {
        return jdbc.update("UPDATE stocks SET user_id = ? WHERE user_id IS NULL", userId);
    }
}
