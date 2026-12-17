package com.lonelyzd.stockledger.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lonelyzd.stockledger.common.ApiException;
import com.lonelyzd.stockledger.domain.Stock;
import com.lonelyzd.stockledger.dto.DividendPlan;
import com.lonelyzd.stockledger.dto.DividendPlanResponse;
import com.lonelyzd.stockledger.repo.PortfolioRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 分红方案自动获取。
 *
 * <p>A 股走东方财富 {@code RPT_SHAREBONUS_DET}（分红送配），港股走 {@code RPT_HKF10_INFO_DIVIDEND}
 * （港股 F10 分红派息）。基金 / ETF、美股、可转债等没有稳定的公开分红方案口径，直接返回
 * available=false 并给出提示，由用户手动填写，不影响原有记账流程。
 *
 * <p>外部接口超时、限流或返回异常时一律降级为“无数据 / 获取失败”，不向上抛错阻塞分红录入。
 */
@Service
public class DividendPlanService {

    private static final Logger log = LoggerFactory.getLogger(DividendPlanService.class);

    private static final String ENDPOINT = "https://datacenter-web.eastmoney.com/api/data/v1/get";
    private static final String A_SHARE_REPORT = "RPT_SHAREBONUS_DET";
    private static final String HK_REPORT = "RPT_HKF10_INFO_DIVIDEND";
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(5);
    private static final long CACHE_TTL_MILLIS = Duration.ofMinutes(10).toMillis();
    private static final int CACHE_MAX_ENTRIES = 300;
    private static final int DEFAULT_LIMIT = 8;
    private static final int MAX_LIMIT = 20;
    private static final BigDecimal TEN = BigDecimal.TEN;

    /** 港股方案说明里的每股派息，如「每股派港币5.3元」「每股派人民币0.5元」。 */
    private static final Pattern PER_SHARE_PATTERN =
            Pattern.compile("每股(?:派|股息)?[^0-9]{0,12}([0-9]+(?:\\.[0-9]+)?)");
    /** 万一数据源给的是「每 10 股派 X 元」，按 10 股折算成每股。 */
    private static final Pattern PER_TEN_SHARE_PATTERN =
            Pattern.compile("每\\s*10\\s*股[^0-9]{0,12}([0-9]+(?:\\.[0-9]+)?)");

    private final ObjectMapper json;
    private final PortfolioRepository repo;
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    private final Map<String, CacheEntry> cache = Collections.synchronizedMap(
            new LinkedHashMap<>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, CacheEntry> eldest) {
                    return size() > CACHE_MAX_ENTRIES;
                }
            });

    public DividendPlanService(ObjectMapper json, PortfolioRepository repo) {
        this.json = json;
        this.repo = repo;
    }

    /**
     * 查询指定股票最近若干期分红方案。stockId 必须是当前账户下的股票，避免越权查询。
     */
    public DividendPlanResponse query(long userId, long stockId, Integer limit) {
        Stock stock = repo.findStock(userId, stockId)
                .orElseThrow(() -> new ApiException(404, "股票不存在"));
        String market = normalizeMarket(stock.market());
        String code = normalizeCode(stock.code());
        int size = normalizeLimit(limit);

        if (code.isEmpty()) {
            return unavailable(code, market, "股票代码为空，请手动填写分红信息");
        }
        if ("A股".equals(market)) {
            if (!code.matches("\\d{6}")) {
                return unavailable(code, market, "该股票代码不是标准 A 股代码，请手动填写分红信息");
            }
            return queryRemote("A|" + code, A_SHARE_REPORT, A_FILTER(code), "REPORT_DATE", size,
                    code, market, true);
        }
        if ("港股".equals(market)) {
            String hkCode = pad(code, 5);
            return queryRemote("HK|" + hkCode, HK_REPORT, HK_FILTER(hkCode), "EX_DIVIDEND_DATE", size,
                    code, market, false);
        }
        return unavailable(code, market, unsupportedMessage(market));
    }

    private DividendPlanResponse queryRemote(String cacheKey, String report, String filter,
                                             String sortColumn, int size, String code, String market,
                                             boolean aShare) {
        CacheEntry cached = cache.get(cacheKey);
        if (cached != null && !cached.expired()) {
            return result(code, market, cached.value());
        }
        List<DividendPlan> items;
        try {
            items = fetch(report, filter, sortColumn, size, aShare);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return unavailable(code, market, "分红方案获取被中断，请稍后重试或手动填写");
        } catch (Exception e) {
            log.debug("分红方案获取失败：{}", e.toString());
            return unavailable(code, market, "分红方案获取失败，请稍后重试或手动填写");
        }
        // 成功拿到的结果（含空结果）都缓存，避免上游异常时反复请求
        cache.put(cacheKey, new CacheEntry(List.copyOf(items), System.currentTimeMillis() + CACHE_TTL_MILLIS));
        return result(code, market, items);
    }

    private static DividendPlanResponse result(String code, String market, List<DividendPlan> items) {
        if (items == null || items.isEmpty()) {
            return new DividendPlanResponse(false, code, market,
                    "暂未查询到该股票的分红方案，请手动填写", List.of());
        }
        return new DividendPlanResponse(true, code, market, null, items);
    }

    private static DividendPlanResponse unavailable(String code, String market, String message) {
        return new DividendPlanResponse(false, code, market, message, List.of());
    }

    private static String unsupportedMessage(String market) {
        if ("基金".equals(market)) {
            return "基金 / ETF 暂不支持自动获取分红方案，请手动填写";
        }
        if ("美股".equals(market)) {
            return "美股暂不支持自动获取分红方案，请手动填写";
        }
        if ("可转债".equals(market)) {
            return "可转债暂不支持自动获取分红方案，请手动填写";
        }
        return (market.isEmpty() ? "该市场" : market) + "暂不支持自动获取分红方案，请手动填写";
    }

    // ---------------- 东方财富数据中心 ----------------

    private List<DividendPlan> fetch(String report, String filter, String sortColumn, int size,
                                     boolean aShare) throws Exception {
        String url = ENDPOINT
                + "?reportName=" + report
                + "&columns=ALL"
                + "&filter=" + URLEncoder.encode(filter, StandardCharsets.UTF_8)
                + "&pageNumber=1"
                + "&pageSize=" + size
                + "&sortColumns=" + sortColumn
                + "&sortTypes=-1"
                + "&source=WEB&client=WEB&_=" + System.currentTimeMillis();
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(REQUEST_TIMEOUT)
                .header("User-Agent", "Mozilla/5.0 stock-ledger")
                .header("Referer", "https://data.eastmoney.com/")
                .GET()
                .build();
        HttpResponse<String> response = http.send(request,
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() != 200) {
            log.debug("分红方案接口返回 HTTP {}，本次降级为空", response.statusCode());
            return List.of();
        }
        JsonNode root = json.readTree(response.body());
        JsonNode data = root.path("result").path("data");
        if (!data.isArray()) {
            return List.of();
        }
        return aShare ? parseAShare(data, size) : parseHk(data, size);
    }

    private List<DividendPlan> parseAShare(JsonNode data, int limit) {
        List<DividendPlan> items = new ArrayList<>();
        for (JsonNode node : data) {
            // 只保留现金分红：PRETAX_BONUS_RMB 为每 10 股税前派息（元）
            BigDecimal perTen = decimal(node, "PRETAX_BONUS_RMB");
            if (perTen == null || perTen.signum() <= 0) {
                continue;
            }
            String exDate = date(node, "EX_DIVIDEND_DATE");
            String payDate = date(node, "PAY_CASH_DATE");
            if (payDate == null) {
                // 部分期次未单独披露派息日，暂以除权除息日代替，用户仍可手动改
                payDate = exDate;
            }
            items.add(new DividendPlan(
                    exDate,
                    payDate,
                    perShare(perTen.divide(TEN, 6, RoundingMode.HALF_UP)),
                    text(node, "IMPL_PLAN_PROFILE"),
                    text(node, "ASSIGN_PROGRESS"),
                    date(node, "REPORT_DATE"),
                    date(node, "EQUITY_RECORD_DATE"),
                    "CNY"));
            if (items.size() >= limit) {
                break;
            }
        }
        return items;
    }

    private List<DividendPlan> parseHk(JsonNode data, int limit) {
        List<DividendPlan> items = new ArrayList<>();
        for (JsonNode node : data) {
            String profile = text(node, "PLAN_EXPLAIN");
            BigDecimal perShare = parsePerShare(profile);
            if (perShare == null || perShare.signum() <= 0) {
                continue;
            }
            String exDate = date(node, "EX_DIVIDEND_DATE");
            String payDate = date(node, "DIVIDEND_DATE");
            if (payDate == null) {
                payDate = exDate;
            }
            items.add(new DividendPlan(
                    exDate,
                    payDate,
                    perShare(perShare),
                    profile,
                    text(node, "ASSIGN_PROGRESS"),
                    text(node, "ASSIGN_PERIOD"),
                    date(node, "RECORD_DATE"),
                    "HKD"));
            if (items.size() >= limit) {
                break;
            }
        }
        return items;
    }

    /** 从「每股派港币5.3元」这类说明中解析每股派息，解析不出返回 null。 */
    static BigDecimal parsePerShare(String profile) {
        if (profile == null || profile.isBlank()) {
            return null;
        }
        String value = profile.replace(",", "").replace("，", "");
        Matcher ten = PER_TEN_SHARE_PATTERN.matcher(value);
        if (ten.find()) {
            return number(ten.group(1));
        }
        Matcher one = PER_SHARE_PATTERN.matcher(value);
        if (one.find()) {
            return number(one.group(1));
        }
        return null;
    }

    private static BigDecimal number(String text) {
        try {
            return new BigDecimal(text);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 每股金额统一保留 6 位小数并去掉末尾的零，避免科学计数法。 */
    private static BigDecimal perShare(BigDecimal value) {
        if (value == null) {
            return null;
        }
        return new BigDecimal(value.setScale(6, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString());
    }

    private static String A_FILTER(String code) {
        return "(SECURITY_CODE=\"" + code + "\")";
    }

    private static String HK_FILTER(String code) {
        return "(SECURITY_CODE=\"" + code + "\")";
    }

    private static String normalizeCode(String raw) {
        String code = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        int dot = code.indexOf('.');
        if (dot > 0) {
            code = code.substring(0, dot);
        }
        return code;
    }

    /** 与前端 feeMarket 的归类保持一致：ETF / LOF / 场内基金统一按「基金」处理。 */
    private static String normalizeMarket(String raw) {
        String value = raw == null ? "" : raw.trim();
        String upper = value.toUpperCase(Locale.ROOT);
        if ("ETF".equals(upper) || "ETF基金".equals(upper) || "LOF".equals(upper)
                || "LOF基金".equals(upper) || "场内基金".equals(value)) {
            return "基金";
        }
        return value;
    }

    private static int normalizeLimit(Integer limit) {
        if (limit == null) {
            return DEFAULT_LIMIT;
        }
        return Math.max(1, Math.min(limit, MAX_LIMIT));
    }

    private static String pad(String code, int length) {
        StringBuilder sb = new StringBuilder(code);
        while (sb.length() < length) {
            sb.insert(0, '0');
        }
        return sb.toString();
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (value.isMissingNode() || value.isNull()) {
            return null;
        }
        String text = value.asText("").trim();
        return text.isEmpty() ? null : text;
    }

    /** 统一截成 YYYY-MM-DD；空值或无法识别的格式返回 null。 */
    private static String date(JsonNode node, String field) {
        String text = text(node, field);
        if (text == null) {
            return null;
        }
        if (text.length() >= 10 && text.charAt(4) == '-' && text.charAt(7) == '-') {
            return text.substring(0, 10);
        }
        return text;
    }

    private static BigDecimal decimal(JsonNode node, String field) {
        JsonNode value = node.path(field);
        if (value.isMissingNode() || value.isNull()) {
            return null;
        }
        if (value.isNumber()) {
            return value.decimalValue();
        }
        String text = value.asText("").trim();
        if (text.isEmpty() || "-".equals(text) || "—".equals(text)) {
            return null;
        }
        return number(text);
    }

    private record CacheEntry(List<DividendPlan> value, long expireAt) {
        boolean expired() {
            return System.currentTimeMillis() > expireAt;
        }
    }
}
