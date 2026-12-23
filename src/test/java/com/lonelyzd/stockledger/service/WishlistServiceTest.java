package com.lonelyzd.stockledger.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lonelyzd.stockledger.common.ApiException;
import com.lonelyzd.stockledger.domain.Stock;
import com.lonelyzd.stockledger.domain.WishlistBuildBatch;
import com.lonelyzd.stockledger.domain.WishlistTargetHistory;
import com.lonelyzd.stockledger.dto.PriceRequest;
import com.lonelyzd.stockledger.dto.Quote;
import com.lonelyzd.stockledger.dto.RefreshResult;
import com.lonelyzd.stockledger.dto.WishlistBuildBatchView;
import com.lonelyzd.stockledger.dto.WishlistBuildPlanRequest;
import com.lonelyzd.stockledger.dto.WishlistBuildPlanView;
import com.lonelyzd.stockledger.dto.WishlistGridResponse;
import com.lonelyzd.stockledger.dto.WishlistHistoryResponse;
import com.lonelyzd.stockledger.dto.WishlistItemView;
import com.lonelyzd.stockledger.dto.WishlistRequest;
import com.lonelyzd.stockledger.dto.WishlistResponse;
import com.lonelyzd.stockledger.dto.WishlistTargetRequest;
import com.lonelyzd.stockledger.dto.WishlistYieldGridRequest;
import com.lonelyzd.stockledger.dto.WishlistYieldTier;
import com.lonelyzd.stockledger.repo.WishlistRepository;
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
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 心选（自选列表）集成测试：真实 SQLite 内存库 + 真实 SQL，行情与日 K 替换为可控桩。
 */
class WishlistServiceTest {

    private static final long ALICE = 1L;
    private static final long BOB = 2L;

    private WishlistService service;

    /** 可控行情桩：只认识 600519，返回固定价；其余代码取不到行情。日 K 按代码可配。 */
    private static final class StubQuotes extends QuoteService {
        BigDecimal price = new BigDecimal("1700.12345");
        final Map<String, List<BigDecimal>> klines = new HashMap<>();

        StubQuotes() {
            super(new ObjectMapper());
        }

        @Override
        public Optional<Quote> quote(String code, String market) {
            if ("600519".equals(code)) {
                return Optional.of(new Quote("600519", "贵州茅台", price, null, null, null));
            }
            return Optional.empty();
        }

        @Override
        public Map<Long, Quote> fetch(List<Stock> stocks) {
            return stocks.stream()
                    .filter(s -> "600519".equals(s.code()))
                    .collect(java.util.stream.Collectors.toMap(Stock::id,
                            s -> new Quote(s.code(), s.name(), price, null, null, null)));
        }

        @Override
        public List<BigDecimal> dailyCloses(String code, String market) {
            return klines.getOrDefault(code, List.of());
        }
    }

    private StubQuotes quotes;

    @BeforeEach
    void setUp() throws Exception {
        SQLiteDataSource sqlite = new SQLiteDataSource();
        sqlite.setUrl("jdbc:sqlite::memory:");
        Connection conn = sqlite.getConnection();
        try (Statement st = conn.createStatement()) {
            st.execute("PRAGMA foreign_keys = ON");
        }
        ScriptUtils.executeSqlScript(conn, new ClassPathResource("schema.sql"));
        JdbcTemplate jdbc = new JdbcTemplate(new SingleConnectionDataSource(conn, true));
        jdbc.update("INSERT INTO users (id, username, password_hash, created_at) VALUES (?,?,?,?)",
                ALICE, "alice", "x", "2026-01-01 00:00:00");
        jdbc.update("INSERT INTO users (id, username, password_hash, created_at) VALUES (?,?,?,?)",
                BOB, "bob", "x", "2026-01-01 00:00:00");
        quotes = new StubQuotes();
        service = new WishlistService(new WishlistRepository(jdbc), quotes, new ObjectMapper());
    }

    private static WishlistRequest req(String code, String market, String price, String priceDate) {
        return new WishlistRequest(code, "名称" + code, market, "CNY",
                price == null ? null : new BigDecimal(price), priceDate, "备注");
    }

    private static WishlistRequest fullReq(String code, String price, String group, String dps,
                                           String mode, String buyPrice, String sellPrice,
                                           String buyYield, String sellYield) {
        return new WishlistRequest(code, "名称" + code, "A股", "CNY",
                price == null ? null : new BigDecimal(price), "2026-12-18", "备注",
                group, dps == null ? null : new BigDecimal(dps), mode,
                buyPrice == null ? null : new BigDecimal(buyPrice),
                sellPrice == null ? null : new BigDecimal(sellPrice),
                buyYield == null ? null : new BigDecimal(buyYield),
                sellYield == null ? null : new BigDecimal(sellYield));
    }

    private WishlistItemView onlyItem(long userId) {
        List<WishlistItemView> items = service.list(userId).items();
        assertEquals(1, items.size());
        return items.get(0);
    }

    // ==================== 原有基础行为（回归） ====================

    @Test
    @DisplayName("新增心选：未填现价时自动取行情，日期取当天")
    void createFillsQuotePrice() {
        long id = service.create(ALICE, req("600519", null, null, null));
        WishlistItemView item = onlyItem(ALICE);
        assertEquals(id, item.id());
        assertEquals("600519", item.code());
        assertEquals("A股", item.market());
        assertEquals(0, new BigDecimal("1700.1235").compareTo(item.currentPrice()));
        assertEquals(LocalDate.now().toString(), item.priceDate());
    }

    @Test
    @DisplayName("取不到行情且未填现价时允许留空")
    void createWithoutQuoteLeavesPriceEmpty() {
        service.create(ALICE, req("000001", "A股", null, null));
        WishlistItemView item = onlyItem(ALICE);
        assertNull(item.currentPrice());
        assertNull(item.priceDate());
    }

    @Test
    @DisplayName("同一账户下代码 + 市场不可重复，不同市场可以并存")
    void duplicateCodeAndMarketRejected() {
        service.create(ALICE, req("600519", "A股", "1700", "2026-12-18"));
        ApiException dup = assertThrows(ApiException.class,
                () -> service.create(ALICE, req("600519", "A股", "1700", "2026-12-18")));
        assertEquals(400, dup.getStatus());
        service.create(ALICE, req("600519", "港股", "1700", "2026-12-18"));
        assertEquals(2, service.list(ALICE).items().size());
    }

    @Test
    @DisplayName("编辑心选：与自身相同不算重复；改日期校验格式")
    void updateSelfAllowedAndDateValidated() {
        long id = service.create(ALICE, req("600519", "A股", "1700", "2026-12-18"));
        service.update(ALICE, id, new WishlistRequest("600519", "贵州茅台", "A股", "CNY",
                new BigDecimal("1750"), "2026-12-19", "改备注"));
        WishlistItemView item = onlyItem(ALICE);
        assertEquals("贵州茅台", item.name());
        assertEquals(0, new BigDecimal("1750").compareTo(item.currentPrice()));
        assertEquals("2026-12-19", item.priceDate());

        assertEquals(400, assertThrows(ApiException.class,
                () -> service.update(ALICE, id, req("600519", "A股", "1750", "20261219"))).getStatus());
    }

    @Test
    @DisplayName("账户隔离：另一个账户看不到也改不动别人的心选")
    void wishlistIsolatedByUser() {
        long id = service.create(ALICE, req("600519", "A股", "1700", "2026-12-18"));

        assertEquals(0, service.list(BOB).items().size());
        assertEquals(404, assertThrows(ApiException.class,
                () -> service.update(BOB, id, req("600519", "A股", "1", "2026-12-18"))).getStatus());
        assertEquals(404, assertThrows(ApiException.class,
                () -> service.updatePrice(BOB, id, new PriceRequest(BigDecimal.ONE, null))).getStatus());
        assertEquals(404, assertThrows(ApiException.class, () -> service.delete(BOB, id)).getStatus());
        service.create(BOB, req("600519", "A股", "1600", "2026-12-18"));
        assertEquals(1, service.list(BOB).items().size());
        assertEquals(1, service.list(ALICE).items().size());
    }

    @Test
    @DisplayName("内联改现价：没给日期自动补当天，价格置空则日期一并置空")
    void updatePriceRules() {
        long id = service.create(ALICE, req("600519", "A股", "1700", "2026-12-18"));
        service.updatePrice(ALICE, id, new PriceRequest(new BigDecimal("1800"), null));
        WishlistItemView item = onlyItem(ALICE);
        assertEquals(0, new BigDecimal("1800").compareTo(item.currentPrice()));
        assertEquals(LocalDate.now().toString(), item.priceDate());

        service.updatePrice(ALICE, id, new PriceRequest(null, null));
        item = onlyItem(ALICE);
        assertNull(item.currentPrice());
        assertNull(item.priceDate());
    }

    @Test
    @DisplayName("批量刷新：有行情的更新，无行情的保留原价并计入失败列表")
    void refreshPricesPartialSuccess() {
        long hit = service.create(ALICE, req("600519", "A股", "1500", "2026-01-01"));
        long miss = service.create(ALICE, req("999999", "A股", "12.5", "2026-01-01"));

        RefreshResult result = service.refreshPrices(ALICE);
        assertEquals(2, result.total());
        assertEquals(1, result.updated());
        assertEquals(1, result.failed());
        assertEquals(List.of("999999"), result.failedCodes());
        assertEquals(LocalDate.now().toString(), result.asOf());

        Map<Long, WishlistItemView> byId = service.list(ALICE).items().stream()
                .collect(java.util.stream.Collectors.toMap(WishlistItemView::id, i -> i));
        assertEquals(0, new BigDecimal("1700.1235").compareTo(byId.get(hit).currentPrice()));
        assertEquals(LocalDate.now().toString(), byId.get(hit).priceDate());
        assertEquals(0, new BigDecimal("12.5").compareTo(byId.get(miss).currentPrice()));
        assertEquals("2026-01-01", byId.get(miss).priceDate());
    }

    @Test
    @DisplayName("空列表刷新与删除后刷新")
    void refreshEmptyAndDelete() {
        RefreshResult empty = service.refreshPrices(ALICE);
        assertEquals(0, empty.total());
        assertTrue(empty.failedCodes().isEmpty());

        long id = service.create(ALICE, req("600519", "A股", "1700", "2026-12-18"));
        service.delete(ALICE, id);
        assertEquals(0, service.list(ALICE).items().size());
        assertEquals(404, assertThrows(ApiException.class, () -> service.delete(ALICE, id)).getStatus());
    }

    // ==================== 新增能力 ====================

    @Test
    @DisplayName("分组：规范化（压缩空白、限长 16）、快捷改分组、候选列表与清空")
    void groupNormalizationAndQuickEdit() {
        long id = service.create(ALICE, fullReq("600519", "1700", " 高息, 蓝筹  ", null,
                null, null, null, null, null));
        WishlistItemView item = onlyItem(ALICE);
        assertEquals("高息 蓝筹", item.group());
        assertEquals(List.of("高息 蓝筹"), service.list(ALICE).knownGroups());
        assertEquals("未分组", service.list(ALICE).ungroupedLabel());

        service.updateGroup(ALICE, id, "养老仓");
        assertEquals("养老仓", onlyItem(ALICE).group());

        String longName = "这是一个超过十六个字符的分组名称示例";
        service.updateGroup(ALICE, id, longName);
        assertEquals(longName.substring(0, 16), onlyItem(ALICE).group());

        service.updateGroup(ALICE, id, "   ");
        assertNull(onlyItem(ALICE).group());
        assertTrue(service.list(ALICE).knownGroups().isEmpty());

        assertEquals(404, assertThrows(ApiException.class,
                () -> service.updateGroup(BOB, id, "x")).getStatus());
    }

    @Test
    @DisplayName("目标双模式：按目标价直接取价，按目标股息率换算目标价并算距目标还差多少")
    void targetDualModeAndGap() {
        // 按目标价：现价 40，买入目标 30（现价高于目标，gap = 30 − 40 = -10，-25%，还差 10）；卖出目标 50（还差 +10，+25%）
        service.create(ALICE, fullReq("600519", "40", null, null,
                "price", "30", "50", null, null));
        WishlistItemView item = onlyItem(ALICE);
        assertEquals("price", item.targetMode());
        assertEquals(0, new BigDecimal("30").compareTo(item.buyTargetPrice()));
        assertEquals(0, new BigDecimal("50").compareTo(item.sellTargetPrice()));
        assertEquals(0, new BigDecimal("-10").compareTo(item.buyGap()));
        assertEquals(0, new BigDecimal("-25").compareTo(item.buyGapPct()));
        assertEquals(0, new BigDecimal("10").compareTo(item.sellGap()));
        assertEquals(0, new BigDecimal("25").compareTo(item.sellGapPct()));
        assertNull(item.currentYield());

        // 按目标股息率：dps=2，现价 50 → 股息率 4%；买入目标股息率 5% → 目标价 40；卖出 2.5% → 80
        long id = service.create(ALICE, fullReq("000001", "50", null, "2",
                "yield", null, null, "5", "2.5"));
        WishlistItemView second = service.list(ALICE).items().stream()
                .filter(v -> v.id().equals(id)).findFirst().orElseThrow();
        assertEquals("yield", second.targetMode());
        assertEquals(0, new BigDecimal("4.00").compareTo(second.currentYield()));
        assertEquals(0, new BigDecimal("40.00").compareTo(second.buyTargetPrice()));
        assertEquals(0, new BigDecimal("80.00").compareTo(second.sellTargetPrice()));
        assertEquals(0, new BigDecimal("-10.00").compareTo(second.buyGap()));
        assertEquals(0, new BigDecimal("30.00").compareTo(second.sellGap()));
        assertEquals(0, new BigDecimal("60.00").compareTo(second.sellGapPct()));

        // 缺 DPS 时按目标股息率无法换算，目标价为 null
        long noDps = service.create(ALICE, fullReq("600000", "20", null, null,
                "yield", null, null, "5", "2"));
        WishlistItemView third = service.list(ALICE).items().stream()
                .filter(v -> v.id().equals(noDps)).findFirst().orElseThrow();
        assertNull(third.buyTargetPrice());
        assertNull(third.buyGap());

        // 现价 28 已低于买入目标 30：gap = 30 − 28 = +2（+7.14%），买方向「已到价」
        long hit = service.create(ALICE, fullReq("601398", "28", null, null,
                "price", "30", "40", null, null));
        WishlistItemView hitView = service.list(ALICE).items().stream()
                .filter(v -> v.id().equals(hit)).findFirst().orElseThrow();
        assertEquals(0, new BigDecimal("30").compareTo(hitView.buyTargetPrice()));
        assertEquals(0, new BigDecimal("2").compareTo(hitView.buyGap()));
        assertEquals(0, new BigDecimal("7.14").compareTo(hitView.buyGapPct()));
        assertTrue(hitView.buyGap().signum() >= 0);
        // 现价 30.5 高于目标 30 仅 0.5（gap = -0.5，-1.64%，3% 内）→ 临近买入价（前端按 buyGap < 0 且 buyGapPct >= -3 判定）
        long near = service.create(ALICE, fullReq("601288", "30.5", null, null,
                "price", "30", "40", null, null));
        WishlistItemView nearView = service.list(ALICE).items().stream()
                .filter(v -> v.id().equals(near)).findFirst().orElseThrow();
        assertEquals(0, new BigDecimal("-0.5").compareTo(nearView.buyGap()));
        assertEquals(0, new BigDecimal("-1.64").compareTo(nearView.buyGapPct()));
        assertTrue(nearView.buyGap().signum() < 0);
    }

    @Test
    @DisplayName("目标留痕：新增带目标记一条；目标没变不重复记；变更后追加且可回查")
    void targetHistoryRecordedOnChange() {
        long id = service.create(ALICE, fullReq("600519", "100", null, "2",
                "price", "80", "120", null, null));
        WishlistHistoryResponse history = service.history(ALICE, id);
        assertEquals(1, history.items().size());
        WishlistTargetHistory first = history.items().get(0);
        assertEquals("price", first.mode());
        assertEquals(0, new BigDecimal("80").compareTo(first.targetBuyPrice()));
        assertEquals("新增心选", first.note());

        // 只改备注 / 现价，目标没变 → 不追加留痕
        service.update(ALICE, id, fullReq("600519", "110", null, "2",
                "price", "80", "120", null, null));
        assertEquals(1, service.history(ALICE, id).items().size());

        // 改目标价 → 追加一条
        service.update(ALICE, id, fullReq("600519", "110", null, "2",
                "price", "70", "130", null, null));
        assertEquals(2, service.history(ALICE, id).items().size());
        assertEquals("编辑心选", service.history(ALICE, id).items().get(0).note());
        assertEquals(0, new BigDecimal("70").compareTo(service.history(ALICE, id).items().get(0).targetBuyPrice()));

        // 快捷改目标 → 追加一条，未传的字段沿用原值
        service.updateTarget(ALICE, id, new WishlistTargetRequest(null, null,
                new BigDecimal("140"), null, null, null, null));
        List<WishlistTargetHistory> latest = service.history(ALICE, id).items();
        assertEquals(3, latest.size());
        assertEquals(0, new BigDecimal("140").compareTo(latest.get(0).targetSellPrice()));
        assertEquals(0, new BigDecimal("70").compareTo(latest.get(0).targetBuyPrice()));
        assertEquals("快捷改目标", latest.get(0).note());
        assertEquals(0, new BigDecimal("140").compareTo(onlyItem(ALICE).targetSellPrice()));

        // 目标完全没变的快捷设置不追加
        service.updateTarget(ALICE, id, new WishlistTargetRequest("price", null,
                new BigDecimal("140"), null, null, null, null));
        assertEquals(3, service.history(ALICE, id).items().size());

        // 未带目标的新增不留痕
        long plain = service.create(ALICE, req("000001", "A股", "10", "2026-12-18"));
        assertTrue(service.history(ALICE, plain).items().isEmpty());
    }

    @Test
    @DisplayName("目标留痕与目标设置的账户隔离")
    void targetAndHistoryIsolatedByUser() {
        long id = service.create(ALICE, fullReq("600519", "100", null, null,
                "price", "80", "120", null, null));
        assertEquals(404, assertThrows(ApiException.class,
                () -> service.updateTarget(BOB, id, new WishlistTargetRequest(null, null, null,
                        null, null, null, null))).getStatus());
        assertEquals(404, assertThrows(ApiException.class, () -> service.history(BOB, id)).getStatus());
        assertEquals(404, assertThrows(ApiException.class,
                () -> service.saveItemGrid(BOB, id, new WishlistYieldGridRequest(List.of()))).getStatus());
        assertEquals(404, assertThrows(ApiException.class,
                () -> service.updateGroup(BOB, id, "g")).getStatus());

        service.create(BOB, fullReq("600519", "100", null, null,
                "price", "90", "110", null, null));
        assertEquals(1, service.list(BOB).items().size());
        assertEquals(1, service.history(ALICE, id).items().size());
    }

    @Test
    @DisplayName("股息率网格：默认档位判定、全局模板保存与清空、单股专属覆盖")
    void yieldGridTemplatesAndSignals() {
        // 默认 2%/3%/5%，现价 50、dps 2.75 → 股息率 5.5% → 高息区 buy
        long id = service.create(ALICE, fullReq("600519", "50", null, "2.75",
                "price", null, null, null, null));
        WishlistItemView item = onlyItem(ALICE);
        assertEquals("global", item.gridSource());
        assertEquals(3, item.gridTiers().size());
        assertEquals("buy", item.gridAction());
        assertEquals("高息区", item.gridLabel());
        assertEquals(0, new BigDecimal("5").compareTo(item.gridTierYield()));

        // 现价 80 → 股息率 3.44% → 落在 3% 档（合理区 hold）
        service.updatePrice(ALICE, id, new PriceRequest(new BigDecimal("80"), null));
        item = onlyItem(ALICE);
        assertEquals(0, new BigDecimal("3.44").compareTo(item.currentYield()));
        assertEquals("hold", item.gridAction());
        assertEquals("合理区", item.gridLabel());
        assertEquals(0, new BigDecimal("3").compareTo(item.gridTierYield()));

        // 现价 100 → 股息率 2.75% → 落在最低档（低息区 sell）
        service.updatePrice(ALICE, id, new PriceRequest(new BigDecimal("100"), null));
        item = onlyItem(ALICE);
        assertEquals("sell", item.gridAction());
        assertEquals("低息区", item.gridLabel());

        // 现价 250 → 股息率 1.1% → 低于最低档按最低档：低息区 sell
        service.updatePrice(ALICE, id, new PriceRequest(new BigDecimal("250"), null));
        item = onlyItem(ALICE);
        assertEquals("sell", item.gridAction());
        assertEquals("低息区", item.gridLabel());
        assertEquals(0, new BigDecimal("0").compareTo(item.gridTierYield()));

        // 全局模板保存：4% 买入、2% 卖出
        WishlistGridResponse saved = service.saveGlobalGrid(ALICE, new WishlistYieldGridRequest(List.of(
                new WishlistYieldTier(new BigDecimal("4"), "buy", "我的高息"),
                new WishlistYieldTier(new BigDecimal("2"), "sell", "我的低息"))));
        assertTrue(saved.custom());
        assertEquals(2, saved.tiers().size());
        assertEquals(0, new BigDecimal("2").compareTo(saved.tiers().get(0).yieldPct()));
        assertEquals("sell", saved.tiers().get(0).action());

        service.updatePrice(ALICE, id, new PriceRequest(new BigDecimal("100"), null)); // 2.75% → 落在 2% 档
        item = onlyItem(ALICE);
        assertEquals("sell", item.gridAction());
        assertEquals("我的低息", item.gridLabel());
        assertEquals(0, new BigDecimal("2").compareTo(item.gridTierYield()));

        // 单股专属覆盖：现价 100、dps 2.75（2.75%），专属档位 3% 以下卖出、3%~5% 持有、5% 以上买入
        service.saveItemGrid(ALICE, id, new WishlistYieldGridRequest(List.of(
                new WishlistYieldTier(new BigDecimal("0"), "sell", "专属卖出"),
                new WishlistYieldTier(new BigDecimal("3"), "hold", "专属持有"),
                new WishlistYieldTier(new BigDecimal("5"), "buy", "专属买入"))));
        item = onlyItem(ALICE);
        assertEquals("custom", item.gridSource());
        assertEquals(3, item.gridTiers().size());
        assertEquals("sell", item.gridAction());
        assertEquals("专属卖出", item.gridLabel());

        // 全局模板清空（恢复内置默认）
        WishlistGridResponse cleared = service.saveGlobalGrid(ALICE, new WishlistYieldGridRequest(List.of()));
        assertTrue(!cleared.custom());
        assertEquals(3, cleared.tiers().size());

        // 单股专属清空 → 回到沿用全局模板（默认：3.44% 落在 3% 档 → hold）
        service.updatePrice(ALICE, id, new PriceRequest(new BigDecimal("80"), null));
        service.saveItemGrid(ALICE, id, new WishlistYieldGridRequest(List.of()));
        item = onlyItem(ALICE);
        assertEquals("global", item.gridSource());
        assertEquals("hold", item.gridAction());
        assertEquals("合理区", item.gridLabel());

        // 档位校验：负数拒绝；未带 dps/现价的条目不参与网格判定
        assertEquals(400, assertThrows(ApiException.class,
                () -> service.saveGlobalGrid(ALICE, new WishlistYieldGridRequest(List.of(
                        new WishlistYieldTier(new BigDecimal("-1"), "buy", null))))).getStatus());
    }

    @Test
    @DisplayName("估值水位：按近 250 个交易日收盘价区间算位置，样本不足则降级为 null")
    void valuationPercentile() {
        // 收盘价 1000..1249（250 个交易日），现价 1124.5 → 分位 50.0
        List<BigDecimal> closes = new ArrayList<>();
        for (int i = 0; i < 250; i++) {
            closes.add(new BigDecimal(1000 + i));
        }
        quotes.klines.put("600519", closes);
        service.create(ALICE, fullReq("600519", "1124.5", null, null,
                "price", null, null, null, null));
        WishlistItemView item = onlyItem(ALICE);
        assertEquals(250, item.valuationDays());
        assertEquals(0, new BigDecimal("1000").compareTo(item.valuationLow()));
        assertEquals(0, new BigDecimal("1249").compareTo(item.valuationHigh()));
        assertEquals(0, new BigDecimal("50.0").compareTo(item.valuationPercentile()));

        // 现价高于区间上限时水位封顶 100
        service.updatePrice(ALICE, onlyItem(ALICE).id(), new PriceRequest(new BigDecimal("2000"), null));
        assertEquals(0, new BigDecimal("100").compareTo(onlyItem(ALICE).valuationPercentile()));

        // 样本不足 → 水位为 null，不报错
        long second = service.create(ALICE, fullReq("000001", "10", null, null,
                "price", null, null, null, null));
        WishlistItemView other = service.list(ALICE).items().stream()
                .filter(v -> v.id().equals(second)).findFirst().orElseThrow();
        assertNull(other.valuationPercentile());
        assertNull(other.valuationLow());
        assertNull(other.valuationHigh());
        assertNull(other.valuationDays());
    }

    // ==================== 建仓规划 ====================

    private static WishlistBuildBatch batch(String price, String amount, Integer quantity, String status,
                                            String executedPrice, Integer executedQuantity,
                                            String executedAt, String note) {
        return new WishlistBuildBatch(
                price == null ? null : new BigDecimal(price),
                amount == null ? null : new BigDecimal(amount),
                quantity, status,
                executedPrice == null ? null : new BigDecimal(executedPrice),
                executedQuantity, executedAt, note);
    }

    @Test
    @DisplayName("建仓规划：按触发价降序、股数折算金额、已执行进度与下一批到价差额")
    void buildPlanNormalizationAndProgress() {
        long id = service.create(ALICE, req("600519", "A股", "50", "2026-12-18"));
        service.saveBuildPlan(ALICE, id, new WishlistBuildPlanRequest(
                new BigDecimal("100000"), "分三批建仓",
                List.of(
                        // 触发价 45 已执行，未填成交价与股数 → 成交价取触发价，金额按计划金额 20000
                        batch("45", "20000", null, "done", null, null, "2026-12-18", "首仓"),
                        // 触发价 55 待执行
                        batch("55", "30000", null, "pending", null, null, null, null),
                        // 触发价 50 已执行，只填股数 200 → 计划金额 50×200=10000；成交价 49.5 × 200 = 9900
                        batch("50", null, 200, "done", "49.5", 200, "2026-12-19", "回调加仓"))));

        WishlistBuildPlanView plan = onlyItem(ALICE).buildPlan();
        assertTrue(plan != null);
        assertEquals(0, new BigDecimal("100000").compareTo(plan.totalAmount()));
        assertEquals(0, new BigDecimal("60000").compareTo(plan.plannedAmount()));
        assertEquals("分三批建仓", plan.note());
        assertEquals(3, plan.totalCount());
        assertEquals(2, plan.doneCount());
        assertEquals(0, new BigDecimal("29900").compareTo(plan.doneAmount()));
        assertEquals(0, new BigDecimal("70100").compareTo(plan.remainingAmount()));
        assertEquals(0, new BigDecimal("29.9").compareTo(plan.progressPct()));

        // 按触发价从高到低：55（待执行）、50（已执行）、45（已执行）
        assertEquals(3, plan.batches().size());
        assertEquals(0, new BigDecimal("55").compareTo(plan.batches().get(0).price()));
        assertEquals(0, new BigDecimal("50").compareTo(plan.batches().get(1).price()));
        assertEquals(0, new BigDecimal("45").compareTo(plan.batches().get(2).price()));

        // 下一批 = 触发价最高的待执行批次 55，相对现价 50 低 5（gap = 触发价 − 现价 = -5，-10%）
        assertEquals(0, plan.nextIndex());
        assertEquals(0, new BigDecimal("55").compareTo(plan.nextPrice()));
        assertEquals(0, new BigDecimal("30000").compareTo(plan.nextAmount()));
        assertEquals(0, new BigDecimal("5").compareTo(plan.nextGap()));
        assertEquals(0, new BigDecimal("10.00").compareTo(plan.nextGapPct()));

        // 55 高于现价 50：现价已低于触发价（gap = +5 ≥ 0）→ 已到价，可执行
        WishlistBuildBatchView pending = plan.batches().get(0);
        assertEquals("pending", pending.status());
        assertTrue(pending.triggered());
        assertEquals(0, BigDecimal.ZERO.compareTo(pending.executedAmount()));

        // 50 触发价 = 现价，gap 为 0，已到价
        WishlistBuildBatchView atPrice = plan.batches().get(1);
        assertEquals(0, new BigDecimal("10000").compareTo(atPrice.amount()));
        assertEquals(0, BigDecimal.ZERO.compareTo(atPrice.gap()));
        assertTrue(atPrice.triggered());
        assertEquals(0, new BigDecimal("9900").compareTo(atPrice.executedAmount()));
        assertEquals("2026-12-19", atPrice.executedAt());

        // 45 低于现价 50，gap = -5：现价尚未跌到 45，未到价；未填成交股数时已执行金额按计划金额
        WishlistBuildBatchView below = plan.batches().get(2);
        assertEquals(0, new BigDecimal("-5").compareTo(below.gap()));
        assertEquals(0, new BigDecimal("-10.00").compareTo(below.gapPct()));
        assertTrue(!below.triggered());
        assertEquals(0, new BigDecimal("20000").compareTo(below.executedAmount()));
        // 未填成交价时默认取触发价
        assertEquals(0, new BigDecimal("45").compareTo(below.executedPrice()));
    }

    @Test
    @DisplayName("建仓规划：未填总投入按批次合计；只填总投入也有效；空请求清空；编辑不变")
    void buildPlanFallbackClearAndPreserve() {
        long id = service.create(ALICE, req("600519", "A股", "50", "2026-12-18"));

        // 未填总投入：总投入取各批计划金额合计；只填股数时按触发价折算
        service.saveBuildPlan(ALICE, id, new WishlistBuildPlanRequest(null, null,
                List.of(batch("10", null, 100, null, null, null, null, null),
                        batch("8", "500", null, "pending", null, null, null, null))));
        WishlistBuildPlanView plan = onlyItem(ALICE).buildPlan();
        assertEquals(0, new BigDecimal("1500").compareTo(plan.totalAmount()));
        assertEquals(0, new BigDecimal("1500").compareTo(plan.plannedAmount()));
        assertEquals(0, new BigDecimal("1500").compareTo(plan.remainingAmount()));
        assertEquals(0, new BigDecimal("0.0").compareTo(plan.progressPct()));
        // 两批 10 / 8 都低于现价 50（gap = 触发价 − 现价 < 0），现价尚未跌到触发价，未到价
        assertTrue(!plan.batches().get(0).triggered());
        assertTrue(!plan.batches().get(1).triggered());
        assertEquals(0, plan.nextIndex());
        assertEquals(0, new BigDecimal("10").compareTo(plan.nextPrice()));

        // 只填总投入、没有批次：仍是有效规划
        service.saveBuildPlan(ALICE, id, new WishlistBuildPlanRequest(
                new BigDecimal("8000"), "先备好资金", List.of()));
        plan = onlyItem(ALICE).buildPlan();
        assertEquals(0, new BigDecimal("8000").compareTo(plan.totalAmount()));
        assertEquals(0, BigDecimal.ZERO.compareTo(plan.plannedAmount()));
        assertEquals(0, plan.totalCount());
        assertEquals(0, plan.doneCount());
        assertNull(plan.nextPrice());
        assertNull(plan.nextGap());
        assertEquals(0, new BigDecimal("0.0").compareTo(plan.progressPct()));

        // 编辑心选、内联改现价、快捷改目标都不影响已有规划
        service.saveBuildPlan(ALICE, id, new WishlistBuildPlanRequest(
                new BigDecimal("8000"), null,
                List.of(batch("48", "4000", null, "pending", null, null, null, null))));
        service.update(ALICE, id, fullReq("600519", "51", "银行", "2",
                "price", "45", "60", null, null));
        service.updatePrice(ALICE, id, new PriceRequest(new BigDecimal("47"), null));
        service.updateTarget(ALICE, id, new WishlistTargetRequest("price", null,
                new BigDecimal("44"), null, null, null, null));
        plan = onlyItem(ALICE).buildPlan();
        assertTrue(plan != null);
        assertEquals(1, plan.totalCount());
        // 现价 47，触发价 48 → 现价已低于触发价，gap = +1（+2.13%），已到价
        assertEquals(0, new BigDecimal("1").compareTo(plan.nextGap()));
        assertEquals(0, new BigDecimal("2.13").compareTo(plan.nextGapPct()));

        // 清空：空请求 / 无总投入且无批次
        service.saveBuildPlan(ALICE, id, null);
        assertNull(onlyItem(ALICE).buildPlan());
        service.saveBuildPlan(ALICE, id, new WishlistBuildPlanRequest(
                new BigDecimal("8000"), null, List.of()));
        service.saveBuildPlan(ALICE, id, new WishlistBuildPlanRequest(null, "无内容", List.of()));
        assertNull(onlyItem(ALICE).buildPlan());
    }

    @Test
    @DisplayName("建仓规划：现价缺失时触发距离为 null 且不标已到价")
    void buildPlanWithoutCurrentPrice() {
        long id = service.create(ALICE, req("000001", "A股", null, null));
        service.saveBuildPlan(ALICE, id, new WishlistBuildPlanRequest(
                new BigDecimal("1000"), null,
                List.of(batch("10", "1000", null, "pending", null, null, null, null))));
        WishlistBuildPlanView plan = onlyItem(ALICE).buildPlan();
        assertTrue(plan != null);
        assertEquals(0, new BigDecimal("10").compareTo(plan.nextPrice()));
        assertEquals(0, new BigDecimal("1000").compareTo(plan.nextAmount()));
        assertNull(plan.nextGap());
        assertNull(plan.nextGapPct());
        assertNull(plan.batches().get(0).gap());
        assertNull(plan.batches().get(0).gapPct());
        assertTrue(!plan.batches().get(0).triggered());
    }

    @Test
    @DisplayName("建仓规划：参数校验与账户隔离")
    void buildPlanValidationAndIsolation() {
        long id = service.create(ALICE, req("600519", "A股", "50", "2026-12-18"));

        // 负数总投入 / 无触发价 / 触发价非正
        assertEquals(400, assertThrows(ApiException.class, () -> service.saveBuildPlan(ALICE, id,
                new WishlistBuildPlanRequest(new BigDecimal("-1"), null, List.of()))).getStatus());
        assertEquals(400, assertThrows(ApiException.class, () -> service.saveBuildPlan(ALICE, id,
                new WishlistBuildPlanRequest(null, null,
                        List.of(batch(null, "100", null, null, null, null, null, null))))).getStatus());
        assertEquals(400, assertThrows(ApiException.class, () -> service.saveBuildPlan(ALICE, id,
                new WishlistBuildPlanRequest(null, null,
                        List.of(batch("0", "100", null, null, null, null, null, null))))).getStatus());

        // 金额与股数至少一项；股数必须大于 0
        assertEquals(400, assertThrows(ApiException.class, () -> service.saveBuildPlan(ALICE, id,
                new WishlistBuildPlanRequest(null, null,
                        List.of(batch("10", null, null, null, null, null, null, null))))).getStatus());
        assertEquals(400, assertThrows(ApiException.class, () -> service.saveBuildPlan(ALICE, id,
                new WishlistBuildPlanRequest(null, null,
                        List.of(batch("10", null, 0, null, null, null, null, null))))).getStatus());

        // 已执行批次必须有合法执行日期
        assertEquals(400, assertThrows(ApiException.class, () -> service.saveBuildPlan(ALICE, id,
                new WishlistBuildPlanRequest(null, null,
                        List.of(batch("10", "100", null, "done", null, null, null, null))))).getStatus());
        assertEquals(400, assertThrows(ApiException.class, () -> service.saveBuildPlan(ALICE, id,
                new WishlistBuildPlanRequest(null, null,
                        List.of(batch("10", "100", null, "done", null, null, "20261218", null))))).getStatus());
        assertEquals(400, assertThrows(ApiException.class, () -> service.saveBuildPlan(ALICE, id,
                new WishlistBuildPlanRequest(null, null,
                        List.of(batch("10", "100", null, "done", null, 0, "2026-12-18", null))))).getStatus());

        // 最多 20 批
        List<WishlistBuildBatch> tooMany = new ArrayList<>();
        for (int i = 0; i < 21; i++) {
            tooMany.add(batch(String.valueOf(10 + i), "100", null, "pending", null, null, null, null));
        }
        assertEquals(400, assertThrows(ApiException.class, () -> service.saveBuildPlan(ALICE, id,
                new WishlistBuildPlanRequest(null, null, tooMany))).getStatus());

        // 失败请求不落库
        assertNull(onlyItem(ALICE).buildPlan());

        // 账户隔离
        assertEquals(404, assertThrows(ApiException.class, () -> service.saveBuildPlan(BOB, id,
                new WishlistBuildPlanRequest(new BigDecimal("1000"), null, List.of()))).getStatus());
    }
}
