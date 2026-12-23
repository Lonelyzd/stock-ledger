package com.lonelyzd.stockledger.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lonelyzd.stockledger.common.ApiException;
import com.lonelyzd.stockledger.domain.Stock;
import com.lonelyzd.stockledger.domain.WishlistBuildBatch;
import com.lonelyzd.stockledger.domain.WishlistBuildPlan;
import com.lonelyzd.stockledger.domain.WishlistItem;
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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 心选（自选列表）服务。
 *
 * <p>心选只跟踪代码、名称、市场、现价、分组、预估每股分红（DPS）与目标参数，
 * 不产生持仓、交易流水和分红，也不参与总资产统计；看好后再「转记持仓」，走正常的新增股票流程。
 *
 * <p>本版补齐的能力（对标股息罐罐）：
 * <ul>
 *   <li>分组：与持仓分组同一套规范化（去空白、限长 16、空串视为未分组）；</li>
 *   <li>目标买卖价双模式：按目标价（price）/ 按目标股息率（yield，换算目标价 = dps × 100 ÷ 股息率）；</li>
 *   <li>目标变更留痕：新增带目标、编辑或快捷改目标导致目标参数变化时自动追加一条，可回查；</li>
 *   <li>股息率网格：全局模板 + 单股专属档位覆盖，按当前股息率判定高息区（买入）/ 合理区 / 低息区（卖出）；</li>
 *   <li>估值水位：近 250 个交易日收盘价区间中的位置（百分位），取不到数据时降级为 null；</li>
 *   <li>建仓规划：计划总投入 + 最多 20 批买入档位（触发价 / 金额或股数），记录每批执行状态与成交，
 *       派生已建仓金额、进度、下一批触发价与距触发价还差多少；</li>
 *   <li>列表派生指标：当前股息率、生效目标价、距目标价还差多少（金额与百分比）。</li>
 * </ul>
 */
@Service
public class WishlistService {

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final String UNGROUPED = "未分组";
    private static final String MODE_PRICE = "price";
    private static final String MODE_YIELD = "yield";
    private static final int MAX_GROUP_LENGTH = 16;
    private static final int MAX_TIERS = 10;
    private static final int MAX_BATCHES = 20;
    private static final int VALID_DAYS_MIN = 20;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /** 内置默认股息率网格：档位 yield 为起始股息率（下限），按升序判定；高息区标买入、低息区标卖出。 */
    private static final List<WishlistYieldTier> DEFAULT_TIERS = List.of(
            new WishlistYieldTier(new BigDecimal("0"), "sell", "低息区"),
            new WishlistYieldTier(new BigDecimal("3"), "hold", "合理区"),
            new WishlistYieldTier(new BigDecimal("5"), "buy", "高息区"));

    private final WishlistRepository repo;
    private final QuoteService quoteService;
    private final ObjectMapper json;

    public WishlistService(WishlistRepository repo, QuoteService quoteService, ObjectMapper json) {
        this.repo = repo;
        this.quoteService = quoteService;
        this.json = json;
    }

    // ==================== 列表 / 视图 ====================

    /**
     * 列表：心选条目 + 派生指标（股息率、生效目标价、距目标价差额、估值水位、网格信号）。
     * 行情取不到时不阻塞，相关指标返回 null，由前端降级显示。
     */
    @Transactional(readOnly = true)
    public WishlistResponse list(long userId) {
        List<WishlistItem> items = repo.findAll(userId);
        List<WishlistYieldTier> globalTiers = loadGlobalTiers(userId);
        List<WishlistItemView> views = new ArrayList<>(items.size());
        for (WishlistItem item : items) {
            List<WishlistYieldTier> tiers = parseTiers(item.yieldGrid());
            String gridSource;
            List<WishlistYieldTier> effective;
            if (tiers.isEmpty()) {
                gridSource = "global";
                effective = globalTiers;
            } else {
                gridSource = "custom";
                effective = tiers;
            }
            views.add(toView(item, effective, gridSource));
        }
        return new WishlistResponse(views, knownGroups(items), UNGROUPED, globalTiers,
                repo.findGridTiers(userId).isPresent());
    }

    private WishlistItemView toView(WishlistItem item, List<WishlistYieldTier> tiers, String gridSource) {
        BigDecimal currentYield = currentYield(item);
        BigDecimal buyTarget = effectiveTarget(item, true);
        BigDecimal sellTarget = effectiveTarget(item, false);
        BigDecimal price = item.currentPrice();
        BigDecimal buyGap = gap(buyTarget, price);
        BigDecimal buyGapPct = gapPct(buyGap, price);
        BigDecimal sellGap = gap(sellTarget, price);
        BigDecimal sellGapPct = gapPct(sellGap, price);

        Valuation valuation = valuation(item);
        GridSignal signal = gridSignal(tiers, currentYield);

        return new WishlistItemView(
                item.id(), item.code(), item.name(), item.market(), item.currency(),
                item.currentPrice(), item.priceDate(), item.note(), item.createdAt(),
                item.group(), item.dps(), item.targetMode(),
                item.targetBuyPrice(), item.targetSellPrice(),
                item.targetBuyYield(), item.targetSellYield(),
                currentYield, buyTarget, sellTarget, buyGap, buyGapPct, sellGap, sellGapPct,
                valuation.percentile(), valuation.low(), valuation.high(), valuation.days(),
                gridSource, tiers, signal.action(), signal.label(), signal.tierYield(),
                buildPlanView(parsePlan(item.buildPlan()), item.currentPrice()));
    }

    /** 当前股息率（%）：dps ÷ 现价 × 100，保留 2 位；任一缺失返回 null。 */
    private static BigDecimal currentYield(WishlistItem item) {
        BigDecimal dps = item.dps();
        BigDecimal price = item.currentPrice();
        if (dps == null || dps.signum() <= 0 || price == null || price.signum() <= 0) {
            return null;
        }
        return dps.multiply(HUNDRED).divide(price, 2, RoundingMode.HALF_UP);
    }

    /** 生效目标价：price 模式直接取目标价；yield 模式按 dps × 100 ÷ 目标股息率换算。 */
    private BigDecimal effectiveTarget(WishlistItem item, boolean buy) {
        String mode = item.targetMode();
        if (mode == null) {
            mode = MODE_PRICE;
        }
        if (MODE_YIELD.equals(mode)) {
            BigDecimal yield = buy ? item.targetBuyYield() : item.targetSellYield();
            if (yield == null || yield.signum() <= 0 || item.dps() == null || item.dps().signum() <= 0) {
                return null;
            }
            return item.dps().multiply(HUNDRED).divide(yield, 2, RoundingMode.HALF_UP);
        }
        return buy ? item.targetBuyPrice() : item.targetSellPrice();
    }

    private static BigDecimal gap(BigDecimal target, BigDecimal price) {
        if (target == null || price == null) {
            return null;
        }
        return target.subtract(price);
    }

    private static BigDecimal gapPct(BigDecimal gap, BigDecimal price) {
        if (gap == null || price == null || price.signum() <= 0) {
            return null;
        }
        return gap.multiply(HUNDRED).divide(price, 2, RoundingMode.HALF_UP);
    }

    /** 估值水位：近 250 个交易日收盘价区间中的位置（0=最低，100=最高）。 */
    private Valuation valuation(WishlistItem item) {
        List<BigDecimal> closes = quoteService.dailyCloses(item.code(), item.market());
        if (closes == null || closes.size() < VALID_DAYS_MIN) {
            return Valuation.EMPTY;
        }
        BigDecimal low = closes.stream().min(Comparator.naturalOrder()).orElse(null);
        BigDecimal high = closes.stream().max(Comparator.naturalOrder()).orElse(null);
        if (low == null || high == null || high.compareTo(low) <= 0) {
            return Valuation.EMPTY;
        }
        BigDecimal current = item.currentPrice() != null && item.currentPrice().signum() > 0
                ? item.currentPrice() : closes.get(closes.size() - 1);
        BigDecimal raw = current.subtract(low).multiply(HUNDRED)
                .divide(high.subtract(low), 1, RoundingMode.HALF_UP);
        BigDecimal percentile = raw.max(BigDecimal.ZERO).min(HUNDRED);
        return new Valuation(percentile, low, high, closes.size());
    }

    /** 股息率网格档位判定：取不超过当前股息率的最高档位；低于最低档位时按最低档位。 */
    private static GridSignal gridSignal(List<WishlistYieldTier> tiers, BigDecimal currentYield) {
        if (tiers == null || tiers.isEmpty() || currentYield == null) {
            return GridSignal.EMPTY;
        }
        List<WishlistYieldTier> sorted = tiers.stream()
                .filter(t -> t != null && t.yieldPct() != null)
                .sorted(Comparator.comparing(WishlistYieldTier::yieldPct))
                .toList();
        if (sorted.isEmpty()) {
            return GridSignal.EMPTY;
        }
        WishlistYieldTier hit = sorted.get(0);
        for (WishlistYieldTier tier : sorted) {
            if (currentYield.compareTo(tier.yieldPct()) >= 0) {
                hit = tier;
            } else {
                break;
            }
        }
        return new GridSignal(normalizeAction(hit.action()), hit.label(), hit.yieldPct());
    }

    private static String normalizeAction(String action) {
        if (action == null) {
            return "hold";
        }
        return switch (action.trim().toLowerCase()) {
            case "buy" -> "buy";
            case "sell" -> "sell";
            default -> "hold";
        };
    }

    private record Valuation(BigDecimal percentile, BigDecimal low, BigDecimal high, Integer days) {
        static final Valuation EMPTY = new Valuation(null, null, null, null);
    }

    private record GridSignal(String action, String label, BigDecimal tierYield) {
        static final GridSignal EMPTY = new GridSignal(null, null, null);
    }

    private static List<String> knownGroups(List<WishlistItem> items) {
        Set<String> groups = new LinkedHashSet<>();
        for (WishlistItem item : items) {
            if (item.group() != null && !item.group().isBlank()) {
                groups.add(item.group());
            }
        }
        return List.copyOf(groups);
    }

    // ==================== 新增 / 编辑 ====================

    @Transactional
    public long create(long userId, WishlistRequest req) {
        String code = req.code().trim();
        String name = req.name().trim();
        String market = blankToDefault(req.market(), "A股");
        String currency = blankToDefault(req.currency(), "CNY");

        if (repo.findByCodeAndMarket(userId, code, market).isPresent()) {
            throw new ApiException("该自选已存在（代码 + 市场重复）");
        }

        BigDecimal price = req.currentPrice();
        String priceDate = blankToNull(req.priceDate());
        if (price == null) {
            // 与新增持仓一致：未填现价时自动取一次行情，取不到就留空
            Optional<Quote> quote = quoteService.quote(code, market);
            if (quote.isPresent()) {
                price = normalizePrice(quote.get().price());
                priceDate = today();
            }
        }
        if (price != null && priceDate == null) {
            priceDate = today();
        }
        if (price == null) {
            priceDate = null;
        }
        checkDate(priceDate, "价格日期", false);

        TargetBlock target = normalizeTarget(req.targetMode(), req.targetBuyPrice(),
                req.targetSellPrice(), req.targetBuyYield(), req.targetSellYield());
        BigDecimal dps = normalizeDps(req.dps());
        String createdAt = now();

        WishlistItem item = new WishlistItem(null, code, name, market, currency, price, priceDate,
                blankToNull(req.note()), createdAt, normalizeGroup(req.group()), dps,
                target.mode(), target.buyPrice(), target.sellPrice(),
                target.buyYield(), target.sellYield(), null, null);
        long id = repo.insert(userId, item);

        // 新增时带了目标参数才留痕，避免无目标的条目产生噪音记录
        if (target.hasAny() || dps != null) {
            recordTargetHistory(userId, id, target, dps, "新增心选");
        }
        return id;
    }

    @Transactional
    public void update(long userId, long id, WishlistRequest req) {
        WishlistItem existing = requireWishlist(userId, id);
        String code = req.code().trim();
        String name = req.name().trim();
        String market = blankToDefault(req.market(), "A股");
        String currency = blankToDefault(req.currency(), "CNY");

        repo.findByCodeAndMarket(userId, code, market).ifPresent(other -> {
            if (!other.id().equals(existing.id())) {
                throw new ApiException("该自选已存在（代码 + 市场重复）");
            }
        });

        BigDecimal price = req.currentPrice();
        String priceDate = blankToNull(req.priceDate());
        if (price != null && priceDate == null) {
            priceDate = today();
        }
        if (price == null) {
            priceDate = null;
        }
        checkDate(priceDate, "价格日期", false);

        TargetBlock target = normalizeTarget(req.targetMode(), req.targetBuyPrice(),
                req.targetSellPrice(), req.targetBuyYield(), req.targetSellYield());
        BigDecimal dps = normalizeDps(req.dps());

        WishlistItem updated = new WishlistItem(existing.id(), code, name, market, currency,
                price, priceDate, blankToNull(req.note()), existing.createdAt(),
                normalizeGroup(req.group()), dps, target.mode(), target.buyPrice(),
                target.sellPrice(), target.buyYield(), target.sellYield(), existing.yieldGrid(),
                existing.buildPlan());
        if (repo.update(userId, id, updated) == 0) {
            throw new ApiException(404, "自选不存在");
        }

        if (targetChanged(existing, target, dps)) {
            recordTargetHistory(userId, id, target, dps, "编辑心选");
        }
    }

    // ==================== 快捷操作 ====================

    @Transactional
    public void updatePrice(long userId, long id, PriceRequest req) {
        requireWishlist(userId, id);
        String priceDate = blankToNull(req.priceDate());
        if (req.price() != null && priceDate == null) {
            priceDate = today();
        }
        if (req.price() == null) {
            priceDate = null;
        }
        checkDate(priceDate, "价格日期", false);
        if (repo.updatePrice(userId, id, req.price(), priceDate) == 0) {
            throw new ApiException(404, "自选不存在");
        }
    }

    /** 列表内快速改分组，不动其它字段。 */
    @Transactional
    public void updateGroup(long userId, long id, String group) {
        requireWishlist(userId, id);
        if (repo.updateGroup(userId, id, normalizeGroup(group)) == 0) {
            throw new ApiException(404, "自选不存在");
        }
    }

    /**
     * 快捷设置目标参数（可只改其中几项）：未传的字段沿用原值；目标参数有变化自动留痕。
     */
    @Transactional
    public void updateTarget(long userId, long id, WishlistTargetRequest req) {
        WishlistItem existing = requireWishlist(userId, id);
        String mode = blankToNull(req.mode()) == null ? existing.targetMode() : req.mode();
        BigDecimal dps = req.dps() == null ? existing.dps() : req.dps();
        TargetBlock target = normalizeTarget(mode,
                req.targetBuyPrice() == null ? existing.targetBuyPrice() : req.targetBuyPrice(),
                req.targetSellPrice() == null ? existing.targetSellPrice() : req.targetSellPrice(),
                req.targetBuyYield() == null ? existing.targetBuyYield() : req.targetBuyYield(),
                req.targetSellYield() == null ? existing.targetSellYield() : req.targetSellYield());
        dps = normalizeDps(dps);

        WishlistItem updated = new WishlistItem(existing.id(), existing.code(), existing.name(),
                existing.market(), existing.currency(), existing.currentPrice(), existing.priceDate(),
                existing.note(), existing.createdAt(), existing.group(), dps, target.mode(),
                target.buyPrice(), target.sellPrice(), target.buyYield(), target.sellYield(),
                existing.yieldGrid(), existing.buildPlan());
        if (repo.updateTarget(userId, id, updated) == 0) {
            throw new ApiException(404, "自选不存在");
        }
        if (targetChanged(existing, target, dps)) {
            recordTargetHistory(userId, id, target, dps,
                    blankToNull(req.note()) == null ? "快捷改目标" : req.note().trim());
        }
    }

    /** 目标变更留痕，按时间倒序。 */
    @Transactional(readOnly = true)
    public WishlistHistoryResponse history(long userId, long id) {
        requireWishlist(userId, id);
        return new WishlistHistoryResponse(repo.findHistory(userId, id));
    }

    // ==================== 股息率网格 ====================

    /** 全局股息率网格模板：未自定义时返回内置默认档位。 */
    @Transactional(readOnly = true)
    public WishlistGridResponse globalGrid(long userId) {
        return new WishlistGridResponse(loadGlobalTiers(userId), repo.findGridTiers(userId).isPresent());
    }

    /** 保存全局股息率网格模板；传空数组恢复内置默认。 */
    @Transactional
    public WishlistGridResponse saveGlobalGrid(long userId, WishlistYieldGridRequest req) {
        List<WishlistYieldTier> tiers = normalizeTiers(req == null ? null : req.tiers());
        if (tiers.isEmpty()) {
            repo.deleteGridTiers(userId);
            return new WishlistGridResponse(DEFAULT_TIERS, false);
        }
        repo.saveGridTiers(userId, toJson(tiers), now());
        return new WishlistGridResponse(tiers, true);
    }

    /** 单股专属股息率网格：传空数组清空（回到沿用全局模板）。 */
    @Transactional
    public void saveItemGrid(long userId, long id, WishlistYieldGridRequest req) {
        requireWishlist(userId, id);
        List<WishlistYieldTier> tiers = normalizeTiers(req == null ? null : req.tiers());
        String value = tiers.isEmpty() ? null : toJson(tiers);
        if (repo.updateYieldGrid(userId, id, value) == 0) {
            throw new ApiException(404, "自选不存在");
        }
    }

    private List<WishlistYieldTier> loadGlobalTiers(long userId) {
        Optional<String> raw = repo.findGridTiers(userId);
        if (raw.isEmpty()) {
            return DEFAULT_TIERS;
        }
        List<WishlistYieldTier> tiers = parseTiers(raw.get());
        return tiers.isEmpty() ? DEFAULT_TIERS : tiers;
    }

    /** 档位校验与规范化：按 yield 升序，动作归一到 buy/sell/hold，最多 10 档。 */
    private static List<WishlistYieldTier> normalizeTiers(List<WishlistYieldTier> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        List<WishlistYieldTier> result = new ArrayList<>();
        for (WishlistYieldTier tier : raw) {
            if (tier == null || tier.yieldPct() == null) {
                continue;
            }
            if (tier.yieldPct().signum() < 0) {
                throw new ApiException(400, "股息率档位不能为负");
            }
            BigDecimal y = tier.yieldPct().setScale(2, RoundingMode.HALF_UP);
            String label = tier.label() == null || tier.label().isBlank()
                    ? null : tier.label().trim();
            if (label != null && label.length() > 16) {
                label = label.substring(0, 16);
            }
            result.add(new WishlistYieldTier(y, normalizeAction(tier.action()), label));
        }
        if (result.size() > MAX_TIERS) {
            throw new ApiException(400, "股息率档位最多 " + MAX_TIERS + " 档");
        }
        result.sort(Comparator.comparing(WishlistYieldTier::yieldPct));
        return List.copyOf(result);
    }

    private String toJson(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (Exception e) {
            throw new ApiException(400, "心选配置保存失败");
        }
    }

    private List<WishlistYieldTier> parseTiers(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        try {
            List<WishlistYieldTier> list = json.readValue(raw,
                    new TypeReference<List<WishlistYieldTier>>() {
                    });
            return list == null ? List.of() : list;
        } catch (Exception e) {
            return List.of();
        }
    }

    // ==================== 建仓规划 ====================

    /**
     * 保存建仓规划（整体覆盖）：最多 20 批，按触发价从高到低排序；批次可带已执行状态。
     * 未填总投入时以各批计划金额合计作为计划总投入；无总投入且无批次表示清空规划。
     */
    @Transactional
    public void saveBuildPlan(long userId, long id, WishlistBuildPlanRequest req) {
        requireWishlist(userId, id);
        WishlistBuildPlan plan = normalizePlan(req);
        String value = plan == null ? null : toJson(plan);
        if (repo.updateBuildPlan(userId, id, value) == 0) {
            throw new ApiException(404, "自选不存在");
        }
    }

    private WishlistBuildPlan normalizePlan(WishlistBuildPlanRequest req) {
        if (req == null) {
            return null;
        }
        BigDecimal total = normalizeAmount(req.totalAmount(), "计划总投入");
        List<WishlistBuildBatch> batches = normalizeBatches(req.batches());
        String note = blankToNull(req.note());
        if (note != null && note.length() > 200) {
            throw new ApiException(400, "规划备注最长 200 个字符");
        }
        if (total == null && batches.isEmpty()) {
            return null;
        }
        if (batches.isEmpty()) {
            // 只填了计划总投入、还没拆批次：同样视为有效规划
            return new WishlistBuildPlan(total, note, now(), List.of());
        }
        return new WishlistBuildPlan(total, note, now(), batches);
    }

    /** 批次校验与规范化：触发价必填且大于 0，金额或股数至少一项，已执行批次需有成交日期。 */
    private List<WishlistBuildBatch> normalizeBatches(List<WishlistBuildBatch> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        if (raw.size() > MAX_BATCHES) {
            throw new ApiException(400, "建仓批次最多 " + MAX_BATCHES + " 批");
        }
        List<WishlistBuildBatch> result = new ArrayList<>();
        int index = 1;
        for (WishlistBuildBatch batch : raw) {
            if (batch == null) {
                continue;
            }
            BigDecimal price = normalizeAmount(batch.price(), "第 " + index + " 批触发价");
            if (price == null || price.signum() <= 0) {
                throw new ApiException(400, "第 " + index + " 批请填写大于 0 的触发价");
            }
            BigDecimal amount = normalizeAmount(batch.amount(), "第 " + index + " 批计划金额");
            Integer quantity = batch.quantity();
            if (quantity != null && quantity <= 0) {
                throw new ApiException(400, "第 " + index + " 批计划股数必须大于 0");
            }
            if (amount == null && quantity == null) {
                throw new ApiException(400, "第 " + index + " 批请填写计划金额或股数");
            }
            if (amount == null) {
                amount = normalizePrice(price.multiply(BigDecimal.valueOf(quantity)));
            }
            boolean done = batch.isDone();
            String status = done ? WishlistBuildBatch.STATUS_DONE : WishlistBuildBatch.STATUS_PENDING;
            BigDecimal executedPrice = null;
            Integer executedQuantity = null;
            String executedAt = null;
            if (done) {
                String day = blankToNull(batch.executedAt());
                checkDate(day, "第 " + index + " 批执行日期", true);
                executedAt = day;
                executedPrice = normalizeAmount(batch.executedPrice(), "第 " + index + " 批执行价");
                if (executedPrice == null || executedPrice.signum() <= 0) {
                    executedPrice = price;
                }
                executedQuantity = batch.executedQuantity();
                if (executedQuantity != null && executedQuantity <= 0) {
                    throw new ApiException(400, "第 " + index + " 批执行股数必须大于 0");
                }
            }
            String note = blankToNull(batch.note());
            if (note != null && note.length() > 100) {
                note = note.substring(0, 100);
            }
            result.add(new WishlistBuildBatch(price, amount, quantity, status,
                    executedPrice, executedQuantity, executedAt, note));
            index++;
        }
        // 触发价越高越先到价买入：降序排列，同价保持录入顺序
        result.sort(Comparator.comparing(WishlistBuildBatch::price).reversed());
        return List.copyOf(result);
    }

    private static BigDecimal normalizeAmount(BigDecimal raw, String label) {
        if (raw == null) {
            return null;
        }
        if (raw.signum() < 0) {
            throw new ApiException(400, label + "不能为负");
        }
        return normalizePrice(raw);
    }

    private WishlistBuildPlan parsePlan(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            WishlistBuildPlan plan = json.readValue(raw, WishlistBuildPlan.class);
            if (plan == null) {
                return null;
            }
            List<WishlistBuildBatch> batches = plan.batches() == null ? List.of() : plan.batches();
            return new WishlistBuildPlan(plan.totalAmount(), plan.note(), plan.updatedAt(), batches);
        } catch (Exception e) {
            return null;
        }
    }

    /** 建仓规划派生视图：已执行 / 剩余 / 进度、下一批触发价与距触发价差额。 */
    private WishlistBuildPlanView buildPlanView(WishlistBuildPlan plan, BigDecimal currentPrice) {
        if (plan == null) {
            return null;
        }
        List<WishlistBuildBatch> batches = plan.batches() == null ? List.of() : plan.batches();
        BigDecimal plannedAmount = BigDecimal.ZERO;
        BigDecimal doneAmount = BigDecimal.ZERO;
        int doneCount = 0;
        WishlistBuildBatchView next = null;
        List<WishlistBuildBatchView> views = new ArrayList<>(batches.size());
        for (int i = 0; i < batches.size(); i++) {
            WishlistBuildBatch b = batches.get(i);
            BigDecimal price = b.price();
            BigDecimal gap = gap(price, currentPrice);
            BigDecimal gapPct = gapPct(gap, currentPrice);
            // 现价 ≤ 触发价（gap = 触发价 − 现价 ≥ 0）视为已到价，可执行
            boolean triggered = gap != null && gap.signum() >= 0;
            boolean done = b.isDone();
            BigDecimal batchAmount = b.amount();
            if (batchAmount == null) {
                batchAmount = BigDecimal.ZERO;
            }
            plannedAmount = plannedAmount.add(batchAmount);
            BigDecimal executedAmount = BigDecimal.ZERO;
            if (done) {
                doneCount++;
                executedAmount = executedAmount(b);
                doneAmount = doneAmount.add(executedAmount);
            } else if (next == null) {
                next = new WishlistBuildBatchView(i, price, b.amount(), b.quantity(), b.status(),
                        b.executedPrice(), b.executedQuantity(), b.executedAt(), b.note(),
                        gap, gapPct, triggered, executedAmount);
            }
            views.add(new WishlistBuildBatchView(i, price, b.amount(), b.quantity(), b.status(),
                    b.executedPrice(), b.executedQuantity(), b.executedAt(), b.note(),
                    gap, gapPct, triggered, executedAmount));
        }
        BigDecimal totalAmount = plan.totalAmount() != null ? plan.totalAmount() : plannedAmount;
        BigDecimal remainingAmount = totalAmount.subtract(doneAmount).max(BigDecimal.ZERO);
        BigDecimal progressPct = totalAmount.signum() > 0
                ? doneAmount.multiply(HUNDRED).divide(totalAmount, 1, RoundingMode.HALF_UP)
                        .min(HUNDRED)
                : null;
        return new WishlistBuildPlanView(totalAmount, plannedAmount, plan.note(), plan.updatedAt(),
                batches.size(), doneCount, doneAmount, remainingAmount, progressPct,
                next == null ? null : next.price(),
                next == null ? null : next.amount(),
                next == null ? null : next.gap(),
                next == null ? null : next.gapPct(),
                next == null ? null : next.index(),
                List.copyOf(views));
    }

    /** 已执行批次的实际金额：成交价 × 成交股数；缺成交股数时按计划金额。 */
    private static BigDecimal executedAmount(WishlistBuildBatch b) {
        if (b.executedPrice() != null && b.executedQuantity() != null
                && b.executedPrice().signum() > 0 && b.executedQuantity() > 0) {
            return normalizePrice(b.executedPrice().multiply(BigDecimal.valueOf(b.executedQuantity())));
        }
        return b.amount() == null ? BigDecimal.ZERO : b.amount();
    }

    // ==================== 删除 / 刷新 ====================

    @Transactional
    public void delete(long userId, long id) {
        requireWishlist(userId, id);
        if (repo.delete(userId, id) == 0) {
            throw new ApiException(404, "自选不存在");
        }
    }

    /**
     * 批量刷心选现价。取不到行情的保留原价，只统计不报错，口径与持仓刷新一致。
     */
    @Transactional
    public RefreshResult refreshPrices(long userId) {
        List<WishlistItem> items = repo.findAll(userId);
        if (items.isEmpty()) {
            return new RefreshResult(0, 0, 0, List.of(), today());
        }
        List<Stock> stocks = items.stream()
                .map(i -> new Stock(i.id(), i.code(), i.name(), i.market(), i.currency(),
                        i.currentPrice(), i.priceDate(), i.note(), null, null, null, i.createdAt()))
                .toList();
        Map<Long, Quote> quotes = quoteService.fetch(stocks);
        String day = today();
        int updated = 0;
        List<String> failed = new ArrayList<>();
        for (WishlistItem item : items) {
            Quote quote = quotes.get(item.id());
            if (quote == null || quote.price() == null || quote.price().signum() <= 0) {
                failed.add(item.code());
                continue;
            }
            BigDecimal price = normalizePrice(quote.price());
            boolean unchanged = item.currentPrice() != null
                    && item.currentPrice().compareTo(price) == 0
                    && day.equals(item.priceDate());
            if (!unchanged) {
                repo.updatePrice(userId, item.id(), price, day);
            }
            updated++;
        }
        return new RefreshResult(stocks.size(), updated, failed.size(), List.copyOf(failed), day);
    }

    // ==================== 目标参数与留痕 ====================

    private record TargetBlock(String mode, BigDecimal buyPrice, BigDecimal sellPrice,
                               BigDecimal buyYield, BigDecimal sellYield) {
        boolean hasAny() {
            return buyPrice != null || sellPrice != null || buyYield != null || sellYield != null;
        }
    }

    private static TargetBlock normalizeTarget(String rawMode, BigDecimal buyPrice,
                                               BigDecimal sellPrice, BigDecimal buyYield,
                                               BigDecimal sellYield) {
        String mode = MODE_YIELD.equalsIgnoreCase(rawMode == null ? "" : rawMode.trim())
                ? MODE_YIELD : MODE_PRICE;
        return new TargetBlock(mode, normalizePrice(buyPrice), normalizePrice(sellPrice),
                normalizeYield(buyYield), normalizeYield(sellYield));
    }

    private static BigDecimal normalizeYield(BigDecimal raw) {
        if (raw == null) {
            return null;
        }
        if (raw.signum() < 0) {
            throw new ApiException(400, "目标股息率不能为负");
        }
        return raw.setScale(2, RoundingMode.HALF_UP);
    }

    private static BigDecimal normalizeDps(BigDecimal raw) {
        if (raw == null) {
            return null;
        }
        if (raw.signum() < 0) {
            throw new ApiException(400, "每股分红不能为负");
        }
        return normalizePrice(raw);
    }

    private static boolean targetChanged(WishlistItem existing, TargetBlock target, BigDecimal dps) {
        String oldMode = existing.targetMode() == null ? MODE_PRICE : existing.targetMode();
        return !oldMode.equals(target.mode())
                || !same(existing.targetBuyPrice(), target.buyPrice())
                || !same(existing.targetSellPrice(), target.sellPrice())
                || !same(existing.targetBuyYield(), target.buyYield())
                || !same(existing.targetSellYield(), target.sellYield())
                || !same(existing.dps(), dps);
    }

    private static boolean same(BigDecimal a, BigDecimal b) {
        if (a == null && b == null) {
            return true;
        }
        if (a == null || b == null) {
            return false;
        }
        return a.compareTo(b) == 0;
    }

    private void recordTargetHistory(long userId, long wishlistId, TargetBlock target,
                                     BigDecimal dps, String note) {
        repo.insertHistory(userId, wishlistId, target.mode(), target.buyPrice(),
                target.sellPrice(), target.buyYield(), target.sellYield(), dps, note, now());
    }

    // ==================== 工具方法 ====================

    private WishlistItem requireWishlist(long userId, long id) {
        return repo.findById(userId, id).orElseThrow(() -> new ApiException(404, "自选不存在"));
    }

    private static BigDecimal normalizePrice(BigDecimal price) {
        if (price == null) {
            return null;
        }
        return new BigDecimal(price.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString());
    }

    private static void checkDate(String value, String label, boolean required) {
        if (value == null || value.isBlank()) {
            if (required) {
                throw new ApiException(label + "不能为空");
            }
            return;
        }
        try {
            LocalDate.parse(value.trim());
        } catch (DateTimeParseException ex) {
            throw new ApiException(label + "格式应为 YYYY-MM-DD");
        }
    }

    /** 分组名去空白、限长 16，空串视为未分组（与持仓分组同一套规则）。 */
    private static String normalizeGroup(String raw) {
        String group = blankToNull(raw);
        if (group == null) {
            return null;
        }
        group = group.replaceAll("[,\\s]+", " ").trim();
        if (group.isEmpty()) {
            return null;
        }
        return group.length() > MAX_GROUP_LENGTH ? group.substring(0, MAX_GROUP_LENGTH) : group;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String blankToDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private static String today() {
        return LocalDate.now().toString();
    }

    private static String now() {
        return LocalDateTime.now().format(DATE_TIME);
    }
}
