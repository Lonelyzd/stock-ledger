package com.lonelyzd.stockledger.service;

import com.lonelyzd.stockledger.common.ApiException;
import com.lonelyzd.stockledger.domain.Memo;
import com.lonelyzd.stockledger.dto.MemoRequest;
import com.lonelyzd.stockledger.dto.MemoStatusRequest;
import com.lonelyzd.stockledger.repo.MemoRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.sqlite.SQLiteDataSource;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Statement;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 备忘录集成测试：真实 SQLite 内存库 + 真实 SQL。
 */
class MemoServiceTest {

    private static final long ALICE = 1L;
    private static final long BOB = 2L;

    private MemoService service;
    private JdbcTemplate jdbc;

    @BeforeEach
    void setUp() throws Exception {
        SQLiteDataSource sqlite = new SQLiteDataSource();
        sqlite.setUrl("jdbc:sqlite::memory:");
        Connection conn = sqlite.getConnection();
        try (Statement st = conn.createStatement()) {
            st.execute("PRAGMA foreign_keys = ON");
        }
        ScriptUtils.executeSqlScript(conn, new ClassPathResource("schema.sql"));
        jdbc = new JdbcTemplate(new SingleConnectionDataSource(conn, true));
        jdbc.update("INSERT INTO users (id, username, password_hash, created_at) VALUES (?,?,?,?)",
                ALICE, "alice", "x", "2026-01-01 00:00:00");
        jdbc.update("INSERT INTO users (id, username, password_hash, created_at) VALUES (?,?,?,?)",
                BOB, "bob", "x", "2026-01-01 00:00:00");
        service = new MemoService(new MemoRepository(jdbc));
    }

    private static MemoRequest req(String code, String side, String price, Long quantity,
                                   String expireDate, String status, String note) {
        return new MemoRequest(code, "名称" + code, "A股", side,
                price == null ? null : new BigDecimal(price), quantity, expireDate, status, note);
    }

    private Memo only(long userId) {
        List<Memo> items = service.list(userId).items();
        assertEquals(1, items.size());
        return items.get(0);
    }

    @Test
    @DisplayName("可记录多条备忘录，待办排在前、同状态按创建时间倒序")
    void createMultipleAndOrder() {
        long first = service.create(ALICE, req("600519", "buy", "1500", 100L, "2026-12-31", null, "等回调"));
        long second = service.create(ALICE, req("600519", "sell", "2000", null, null, null, "到价卖"));
        long third = service.create(ALICE, req("000001", "buy", "10.5", null, "2027-01-15", "done", "已成交"));

        List<Memo> items = service.list(ALICE).items();
        assertEquals(3, items.size());
        assertEquals(second, items.get(0).id());
        assertEquals(first, items.get(1).id());
        assertEquals(third, items.get(2).id());

        Memo done = items.get(2);
        assertEquals("done", done.status());
        assertNotNull(done.doneAt());
        assertEquals("10.5", done.price().toPlainString());
        assertEquals(100L, items.get(1).quantity());
        assertNull(items.get(0).quantity());
    }

    @Test
    @DisplayName("新增时状态留空默认待办，done_at 为空")
    void defaultStatusPending() {
        service.create(ALICE, req("600519", "buy", "1500", null, null, null, null));
        Memo memo = only(ALICE);
        assertEquals("pending", memo.status());
        assertNull(memo.doneAt());
        assertEquals("A股", memo.market());
        assertEquals("buy", memo.side());
    }

    @Test
    @DisplayName("编辑可修改股票、方向、价位、数量、有效期与备注")
    void updateFields() {
        long id = service.create(ALICE, req("600519", "buy", "1500", null, "2026-12-31", null, "旧备注"));
        service.update(ALICE, id, req("000001", "sell", "12.3", 200L, "2027-03-01", "pending", "新备注"));

        Memo memo = only(ALICE);
        assertEquals("000001", memo.code());
        assertEquals("名称000001", memo.name());
        assertEquals("sell", memo.side());
        assertEquals("12.3", memo.price().toPlainString());
        assertEquals(200L, memo.quantity());
        assertEquals("2027-03-01", memo.expireDate());
        assertEquals("新备注", memo.note());
    }

    @Test
    @DisplayName("状态切换：待办 → 已完成写 done_at，恢复待办清空，取消同样清空")
    void switchStatus() {
        long id = service.create(ALICE, req("600519", "buy", "1500", null, null, null, null));

        service.updateStatus(ALICE, id, new MemoStatusRequest("done"));
        Memo done = only(ALICE);
        assertEquals("done", done.status());
        assertNotNull(done.doneAt());

        service.updateStatus(ALICE, id, new MemoStatusRequest("pending"));
        Memo pending = only(ALICE);
        assertEquals("pending", pending.status());
        assertNull(pending.doneAt());

        service.updateStatus(ALICE, id, new MemoStatusRequest("canceled"));
        Memo canceled = only(ALICE);
        assertEquals("canceled", canceled.status());
        assertNull(canceled.doneAt());
    }

    @Test
    @DisplayName("非法方向 / 状态 / 日期格式返回 400")
    void rejectsInvalidInput() {
        ApiException side = assertThrows(ApiException.class,
                () -> service.create(ALICE, req("600519", "hold", "1500", null, null, null, null)));
        assertEquals(400, side.getStatus());

        ApiException status = assertThrows(ApiException.class,
                () -> service.create(ALICE, req("600519", "buy", "1500", null, null, "unknown", null)));
        assertEquals(400, status.getStatus());

        ApiException date = assertThrows(ApiException.class,
                () -> service.create(ALICE, req("600519", "buy", "1500", null, "2026/12/31", null, null)));
        assertEquals(400, date.getStatus());
        assertTrue(date.getMessage().contains("YYYY-MM-DD"));

        ApiException price = assertThrows(ApiException.class,
                () -> service.create(ALICE, req("600519", "buy", null, null, null, null, null)));
        assertEquals(400, price.getStatus());
    }

    @Test
    @DisplayName("账户隔离：改不动、删不掉、也看不到别人的备忘录")
    void accountIsolation() {
        long id = service.create(ALICE, req("600519", "buy", "1500", null, null, null, null));

        assertEquals(0, service.list(BOB).items().size());

        ApiException update = assertThrows(ApiException.class,
                () -> service.update(BOB, id, req("600519", "buy", "1600", null, null, null, null)));
        assertEquals(404, update.getStatus());

        ApiException status = assertThrows(ApiException.class,
                () -> service.updateStatus(BOB, id, new MemoStatusRequest("done")));
        assertEquals(404, status.getStatus());

        ApiException delete = assertThrows(ApiException.class, () -> service.delete(BOB, id));
        assertEquals(404, delete.getStatus());

        assertEquals(0, only(ALICE).price().compareTo(new BigDecimal("1500")));
    }

    @Test
    @DisplayName("删除后列表为空，重复删除返回 404")
    void deleteMemo() {
        long id = service.create(ALICE, req("600519", "buy", "1500", null, null, null, null));
        service.delete(ALICE, id);
        assertEquals(0, service.list(ALICE).items().size());

        ApiException missing = assertThrows(ApiException.class, () -> service.delete(ALICE, id));
        assertEquals(404, missing.getStatus());
    }

    @Test
    @DisplayName("同一只股票可有多条不同价位 / 方向的备忘")
    void sameStockMultipleMemos() {
        service.create(ALICE, req("600519", "buy", "1400", null, null, null, null));
        service.create(ALICE, req("600519", "buy", "1500", null, null, null, null));
        service.create(ALICE, req("600519", "sell", "1800", null, null, null, null));
        assertEquals(3, service.list(ALICE).items().size());
    }
}
