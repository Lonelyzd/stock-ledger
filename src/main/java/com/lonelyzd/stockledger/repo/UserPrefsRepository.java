package com.lonelyzd.stockledger.repo;

import com.lonelyzd.stockledger.domain.CostBasis;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * 用户级偏好（当前只有成本口径）。没有记录时返回默认值，不写库。
 */
@Repository
public class UserPrefsRepository {

    private final JdbcTemplate jdbc;

    public UserPrefsRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public CostBasis costBasis(long userId) {
        Optional<String> code = findCostBasis(userId);
        return code.map(CostBasis::parse).orElse(CostBasis.AVERAGE);
    }

    public Optional<String> findCostBasis(long userId) {
        List<String> list = jdbc.query(
                "SELECT cost_basis FROM user_prefs WHERE user_id = ?",
                (rs, rowNum) -> rs.getString("cost_basis"), userId);
        return list.stream().findFirst();
    }

    /** SQLite 3.24+ 支持 UPSERT：user_id 为主键，重复保存只更新口径。 */
    public void saveCostBasis(long userId, CostBasis basis, String updatedAt) {
        jdbc.update("INSERT INTO user_prefs (user_id, cost_basis, updated_at) VALUES (?, ?, ?) "
                        + "ON CONFLICT(user_id) DO UPDATE SET "
                        + "cost_basis = excluded.cost_basis, updated_at = excluded.updated_at",
                userId, basis.code(), updatedAt);
    }
}
