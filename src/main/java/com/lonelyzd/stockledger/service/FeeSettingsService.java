package com.lonelyzd.stockledger.service;

import com.lonelyzd.stockledger.domain.UserSettings;
import com.lonelyzd.stockledger.dto.SettingsRequest;
import com.lonelyzd.stockledger.repo.UserSettingsRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 用户级费用参数：按市场读取（缺省回落该市场默认值）、保存、按费率试算费用。
 * 费率单位统一为百分比，入库前不再换算。
 * <p>
 * ETF（市场「基金」）与股票（市场「A股」）的费率、费用结构彼此独立：
 * 场内基金免印花税、免过户费，只收佣金；A 股卖出收印花税、买卖双向收过户费。
 */
@Service
public class FeeSettingsService {

    /** 默认市场：未指定市场、旧数据迁移时统一归入 A 股。 */
    public static final String DEFAULT_MARKET = "A股";

    /** 前端市场下拉与费率 Tab 的固定顺序；自定义市场排在后面。 */
    public static final List<String> SUPPORTED_MARKETS =
            List.of("A股", "港股", "美股", "基金", "可转债", "其他");

    /** A 股常见默认：佣金万 2.5（买卖各一档）、印花税 0.05%（仅卖出）、过户费万 0.1（双向）、最低佣金 5 元。 */
    public static final BigDecimal DEFAULT_BUY_RATE = new BigDecimal("0.025");
    public static final BigDecimal DEFAULT_SELL_RATE = new BigDecimal("0.025");
    public static final BigDecimal DEFAULT_STAMP_TAX_RATE = new BigDecimal("0.05");
    public static final BigDecimal DEFAULT_TRANSFER_FEE_RATE = new BigDecimal("0.001");
    public static final BigDecimal DEFAULT_MIN_COMMISSION = new BigDecimal("5");

    /** 港股印花税双向 0.1%，与 A 股「仅卖出」不同，因此单独给一档默认值。 */
    public static final BigDecimal DEFAULT_HK_STAMP_TAX_RATE = new BigDecimal("0.1");

    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final JdbcTemplate jdbc;
    private final UserSettingsRepository repo;

    public FeeSettingsService(JdbcTemplate jdbc, UserSettingsRepository repo) {
        this.jdbc = jdbc;
        this.repo = repo;
    }

    /**
     * 读取指定市场的费率；该市场未配置过则返回该市场的默认值（不落库）。
     * 调用方负责传入股票所属市场，从而让 ETF 与股票各用各的费率。
     */
    public UserSettings effective(long userId, String market) {
        String normalized = normalizeMarket(market);
        return repo.findByUserId(userId, normalized)
                .orElseGet(() -> defaults(userId, normalized));
    }

    /**
     * 读取用户全部市场费率，按市场分组，供 GET /api/settings 使用。
     * 顺序为：默认 A 股 → 固定市场列表 → 用户已配置市场 → 用户持仓涉及的市场。
     */
    public Map<String, UserSettings> effectiveAll(long userId) {
        Set<String> markets = new LinkedHashSet<>();
        markets.add(DEFAULT_MARKET);
        markets.addAll(SUPPORTED_MARKETS);
        for (UserSettings settings : repo.findByUserId(userId)) {
            markets.add(settings.market());
        }
        for (String market : heldMarkets(userId)) {
            markets.add(normalizeMarket(market));
        }
        Map<String, UserSettings> result = new LinkedHashMap<>();
        for (String market : markets) {
            result.put(market, effective(userId, market));
        }
        return result;
    }

    public UserSettings save(long userId, SettingsRequest req) {
        String market = normalizeMarket(req.market());
        repo.upsert(userId, market, req.buyCommissionRate(), req.sellCommissionRate(), req.stampTaxRate(),
                req.transferFeeRate(), req.minCommission(), req.autoFee(),
                LocalDateTime.now().format(DATE_TIME));
        return effective(userId, market);
    }

    /**
     * 按指定市场的费率试算一笔成交的费用。
     *
     * @param side    买卖方向（buy / sell）
     * @param amount  成交金额（成交价 × 数量）
     * @param market  股票所属市场，决定印花税 / 过户费是否适用
     */
    public FeeQuote quote(UserSettings settings, String side, BigDecimal amount, String market) {
        BigDecimal turnover = amount == null ? BigDecimal.ZERO : amount;
        String normalized = normalizeMarket(market);
        boolean sell = "sell".equals(side);

        BigDecimal rate = sell ? settings.sellCommissionRate() : settings.buyCommissionRate();
        BigDecimal commission = percentOf(turnover, rate);
        // 只有存在佣金费率时才套用最低佣金，避免「零佣金渠道」被强收 5 元
        if (rate != null && rate.signum() > 0 && settings.minCommission() != null
                && commission.compareTo(settings.minCommission()) < 0) {
            commission = settings.minCommission();
        }

        BigDecimal stampTax = stampTaxApplies(normalized, sell)
                ? percentOf(turnover, settings.stampTaxRate())
                : BigDecimal.ZERO;
        BigDecimal transferFee = transferFeeApplies(normalized)
                ? percentOf(turnover, settings.transferFeeRate())
                : BigDecimal.ZERO;
        return new FeeQuote(commission, stampTax, transferFee);
    }

    /** A 股印花税仅卖出收取；港股买卖双向；ETF/基金、可转债、美股不收。 */
    private static boolean stampTaxApplies(String market, boolean sell) {
        if (DEFAULT_MARKET.equals(market)) {
            return sell;
        }
        if ("港股".equals(market)) {
            return true;
        }
        return false;
    }

    /** 过户费只有 A 股（中国结算）收取，ETF/基金、港股、美股均无。 */
    private static boolean transferFeeApplies(String market) {
        return DEFAULT_MARKET.equals(market);
    }

    /** 市场归一化：空值回落 A 股，ETF 别名统一归入「基金」，避免同名市场被拆成多条费率。 */
    public static String normalizeMarket(String market) {
        if (market == null) {
            return DEFAULT_MARKET;
        }
        String value = market.trim();
        if (value.isEmpty()) {
            return DEFAULT_MARKET;
        }
        if ("ETF".equalsIgnoreCase(value) || "ETF基金".equalsIgnoreCase(value)
                || "LOF".equalsIgnoreCase(value) || "LOF基金".equalsIgnoreCase(value)
                || "场内基金".equals(value)) {
            return "基金";
        }
        return value;
    }

    /** 各市场默认费率：A 股含印花税与过户费，ETF/基金只收佣金，其余市场默认免印花税与过户费。 */
    private static UserSettings defaults(long userId, String market) {
        BigDecimal stampTax = BigDecimal.ZERO;
        BigDecimal transferFee = BigDecimal.ZERO;
        if (DEFAULT_MARKET.equals(market)) {
            stampTax = DEFAULT_STAMP_TAX_RATE;
            transferFee = DEFAULT_TRANSFER_FEE_RATE;
        } else if ("港股".equals(market)) {
            stampTax = DEFAULT_HK_STAMP_TAX_RATE;
        }
        return new UserSettings(userId, market, DEFAULT_BUY_RATE, DEFAULT_SELL_RATE,
                stampTax, transferFee, DEFAULT_MIN_COMMISSION, true);
    }

    /** 用户持仓中出现的市场，保证费率 Tab 覆盖用户实际持有的品种。 */
    private List<String> heldMarkets(long userId) {
        List<String> markets = jdbc.queryForList(
                "SELECT DISTINCT market FROM stocks WHERE user_id = ? AND market IS NOT NULL",
                String.class, userId);
        List<String> normalized = new ArrayList<>();
        for (String market : markets) {
            normalized.add(normalizeMarket(market));
        }
        return normalized;
    }

    private static BigDecimal percentOf(BigDecimal amount, BigDecimal percent) {
        if (percent == null || percent.signum() == 0) {
            return BigDecimal.ZERO;
        }
        return amount.multiply(percent).divide(HUNDRED, 2, RoundingMode.HALF_UP);
    }

    /** 试算结果：佣金、印花税、过户费（过户费写入交易的「其他费用」）。 */
    public record FeeQuote(BigDecimal commission, BigDecimal stampTax, BigDecimal transferFee) {
    }
}
