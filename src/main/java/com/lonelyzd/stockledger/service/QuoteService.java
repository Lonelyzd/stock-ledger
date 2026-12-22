package com.lonelyzd.stockledger.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lonelyzd.stockledger.domain.Stock;
import com.lonelyzd.stockledger.dto.Quote;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * 现价自动获取。
 *
 * <p>主源为腾讯行情（qt.gtimg.cn，覆盖 A 股 / 港股 / 美股 / 场内基金 / 可转债），
 * 备源为东方财富 push2；两者都取不到时返回空结果，调用方保留原有现价，不影响记账主流程。
 */
@Service
public class QuoteService {

    private static final Logger log = LoggerFactory.getLogger(QuoteService.class);

    private static final String TENCENT_ENDPOINT = "https://qt.gtimg.cn/q=";
    private static final String TENCENT_KLINE_ENDPOINT =
            "https://web.ifzq.gtimg.cn/appstock/app/fqkline/get?param=";
    private static final String EM_ENDPOINT = "https://push2.eastmoney.com/api/qt/ulist.np/get";
    private static final String EM_FIELDS = "f12,f13,f14,f2,f18";
    private static final Charset GBK = Charset.forName("GBK");

    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(4);
    private static final long CACHE_TTL_MILLIS = Duration.ofSeconds(60).toMillis();
    private static final int CACHE_MAX_ENTRIES = 500;
    private static final int BATCH_SIZE = 50;
    /** 东方财富兜底最多尝试的品种数，避免网络不通时长时间阻塞。 */
    private static final int FALLBACK_LIMIT = 20;

    private static final Duration KLINE_TIMEOUT = Duration.ofSeconds(3);
    private static final long KLINE_TTL_MILLIS = Duration.ofMinutes(10).toMillis();
    private static final long KLINE_EMPTY_TTL_MILLIS = Duration.ofSeconds(60).toMillis();
    private static final int KLINE_CACHE_MAX = 300;
    /** 估值水位用近 250 个交易日；历史日 K 最多取 800 根（腾讯上限，约覆盖 3 年）。 */
    private static final int KLINE_BARS_VALUATION = 250;
    private static final int KLINE_BARS_MAX = 800;
    /** 相邻两根日 K 间隔超过该天数视为数据断层，丢掉断层之前的历史，避免拼出失真的长序列。 */
    private static final long KLINE_MAX_GAP_DAYS = 45;

    private final ObjectMapper json;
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

    /** 日 K 线缓存：估值水位不需要实时，缓存 10 分钟（失败结果 60 秒）。 */
    private final Map<String, KlineEntry> klineCache = Collections.synchronizedMap(
            new LinkedHashMap<>(32, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, KlineEntry> eldest) {
                    return size() > KLINE_CACHE_MAX;
                }
            });

    /** 单根日 K：日期（YYYY-MM-DD）+ 收盘价（A 股 / 场内基金为前复权，港股为不复权原始价）。 */
    public record DailyBar(String date, BigDecimal close) {
    }

    private record KlineEntry(List<DailyBar> bars, long expireAt) {
    }

    public QuoteService(ObjectMapper json) {
        this.json = json;
    }

    /** 单个品种查询，供添加股票时预览行情。 */
    public Optional<Quote> quote(String code, String market) {
        String key = tencentCode(code, market);
        if (key == null) {
            return Optional.empty();
        }
        Quote cached = cacheGet(key);
        if (valid(cached)) {
            return Optional.of(cached);
        }
        Quote quote = tencentQuery(List.of(key)).get(key);
        if (valid(quote)) {
            cachePut(key, quote);
            return Optional.of(quote);
        }
        Optional<Quote> fallback = eastmoneyQuote(code, market);
        fallback.ifPresent(q -> cachePut(key, q));
        return fallback;
    }

    /**
     * 批量取价，返回 stockId -> 行情。取不到的股票不会出现在结果里。
     */
    public Map<Long, Quote> fetch(List<Stock> stocks) {
        Map<Long, Quote> result = new HashMap<>();
        if (stocks == null || stocks.isEmpty()) {
            return result;
        }

        Map<String, List<Long>> byKey = new LinkedHashMap<>();
        Map<Long, Stock> byId = new HashMap<>();
        for (Stock stock : stocks) {
            String key = tencentCode(stock.code(), stock.market());
            if (key == null) {
                continue;
            }
            Quote cached = cacheGet(key);
            if (valid(cached)) {
                result.put(stock.id(), cached);
                continue;
            }
            byKey.computeIfAbsent(key, k -> new ArrayList<>()).add(stock.id());
            byId.put(stock.id(), stock);
        }

        if (!byKey.isEmpty()) {
            for (Map.Entry<String, Quote> entry : tencentQuery(new ArrayList<>(byKey.keySet())).entrySet()) {
                Quote quote = entry.getValue();
                if (!valid(quote)) {
                    continue;
                }
                cachePut(entry.getKey(), quote);
                for (Long id : byKey.getOrDefault(entry.getKey(), List.of())) {
                    result.put(id, quote);
                }
            }
        }

        // 主源未命中的，按只走东方财富兜底
        int fallbackTried = 0;
        for (Map.Entry<String, List<Long>> entry : byKey.entrySet()) {
            List<Long> ids = entry.getValue();
            if (ids.isEmpty() || result.containsKey(ids.get(0))) {
                continue;
            }
            if (fallbackTried >= FALLBACK_LIMIT) {
                break;
            }
            fallbackTried++;
            Stock stock = byId.get(ids.get(0));
            if (stock == null) {
                continue;
            }
            Optional<Quote> quote = eastmoneyQuote(stock.code(), stock.market());
            if (quote.isPresent()) {
                cachePut(entry.getKey(), quote.get());
                for (Long id : ids) {
                    result.put(id, quote.get());
                }
            }
        }
        return result;
    }

    // ---------------- 腾讯日 K 线（估值水位） ----------------

    /**
     * 取近 250 个交易日收盘价（按日期升序）。取不到、解析失败或样本异常时返回空列表，不抛错。
     * 用于心选的「估值水位」：当前价处于近一年区间中的位置。
     */
    public List<BigDecimal> dailyCloses(String code, String market) {
        return dailyBars(code, market, KLINE_BARS_VALUATION).stream().map(DailyBar::close).toList();
    }

    /**
     * 取近 {@code bars} 根日 K（含日期与收盘价，按日期升序），默认 250 根、最多 800 根。
     * 心选估值水位等场景可取指定根数；缓存键按 key + 根数区分，取不到时返回空列表不抛错。
     */
    public List<DailyBar> dailyBars(String code, String market, int bars) {
        return dailyBarsInternal(code, market, bars);
    }

    /** 兼容 250 根估值水位口径的重载（默认根数）。 */
    public List<DailyBar> dailyBars(String code, String market) {
        return dailyBarsInternal(code, market, KLINE_BARS_VALUATION);
    }

    private List<DailyBar> dailyBarsInternal(String code, String market, int bars) {
        String key = tencentCode(code, market);
        if (key == null) {
            return List.of();
        }
        int want = Math.max(1, Math.min(bars, KLINE_BARS_MAX));
        String cacheKey = key + ":" + want;
        KlineEntry cached = klineCache.get(cacheKey);
        long now = System.currentTimeMillis();
        if (cached != null && cached.expireAt() > now) {
            return cached.bars();
        }
        List<DailyBar> result = tencentKline(key, want);
        long ttl = result.isEmpty() ? KLINE_EMPTY_TTL_MILLIS : KLINE_TTL_MILLIS;
        klineCache.put(cacheKey, new KlineEntry(result, now + ttl));
        return result;
    }

    private List<DailyBar> tencentKline(String key, int bars) {
        String url = TENCENT_KLINE_ENDPOINT + key + ",day,,," + bars + ",qfq";
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(KLINE_TIMEOUT)
                    .header("User-Agent", "Mozilla/5.0 stock-ledger")
                    .header("Referer", "https://gu.qq.com/")
                    .GET()
                    .build();
            HttpResponse<String> response = http.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                log.debug("腾讯日 K 返回 HTTP {}，跳过", response.statusCode());
                return List.of();
            }
            return parseTencentKline(response.body(), key);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return List.of();
        } catch (Exception e) {
            log.debug("腾讯日 K 获取失败，跳过：{}", e.toString());
            return List.of();
        }
    }

    /**
     * 解析腾讯日 K：{@code data.{key}.qfqday}（A 股前复权）优先，其次 {@code day}（港股 / 美股）。
     * 每行形如 [date, open, close, high, low, volume]，索引 2 为收盘价。
     *
     * <p>美股隔夜行情在腾讯源里会返回历史上的一条刻度和最近一天，中间数以年计地断层；
     * 这里把间隔超过 {@value #KLINE_MAX_GAP_DAYS} 天的旧数据整体丢弃，只保留最近一段连续的日 K，
     * 避免把断层两端的日期拼成一条假的长序列。
     */
    private List<DailyBar> parseTencentKline(String body, String key) {
        JsonNode root;
        try {
            root = json.readTree(body);
        } catch (Exception e) {
            return List.of();
        }
        JsonNode node = root.path("data").path(key);
        if (!node.isObject()) {
            return List.of();
        }
        JsonNode rows = node.path("qfqday");
        if (!rows.isArray()) {
            rows = node.path("day");
        }
        if (!rows.isArray()) {
            return List.of();
        }
        Map<String, BigDecimal> byDate = new java.util.TreeMap<>();
        for (JsonNode row : rows) {
            if (!row.isArray() || row.size() < 3) {
                continue;
            }
            String date = row.get(0).asText("").trim();
            BigDecimal close = decimal(row.get(2));
            if (!date.matches("\\d{4}-\\d{2}-\\d{2}") || close == null || close.signum() <= 0) {
                continue;
            }
            byDate.put(date, close);
        }
        if (byDate.isEmpty()) {
            return List.of();
        }
        List<DailyBar> out = new ArrayList<>(byDate.size());
        java.time.LocalDate prev = null;
        for (Map.Entry<String, BigDecimal> e : byDate.entrySet()) {
            java.time.LocalDate cur = java.time.LocalDate.parse(e.getKey());
            if (prev != null && java.time.temporal.ChronoUnit.DAYS.between(prev, cur) > KLINE_MAX_GAP_DAYS) {
                /* 出现长断层：之前的数据都作废，只保留断层之后那一段 */
                out.clear();
            }
            out.add(new DailyBar(e.getKey(), e.getValue()));
            prev = cur;
        }
        return List.copyOf(out);
    }

    // ---------------- 腾讯行情 ----------------

    private Map<String, Quote> tencentQuery(List<String> keys) {
        Map<String, Quote> result = new HashMap<>();
        for (int from = 0; from < keys.size(); from += BATCH_SIZE) {
            List<String> chunk = keys.subList(from, Math.min(from + BATCH_SIZE, keys.size()));
            result.putAll(tencentQueryChunk(chunk));
        }
        return result;
    }

    private Map<String, Quote> tencentQueryChunk(List<String> keys) {
        Map<String, Quote> result = new HashMap<>();
        if (keys.isEmpty()) {
            return result;
        }
        String url = TENCENT_ENDPOINT + String.join(",", keys);
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(REQUEST_TIMEOUT)
                    .header("User-Agent", "Mozilla/5.0 stock-ledger")
                    .header("Referer", "https://gu.qq.com/")
                    .GET()
                    .build();
            HttpResponse<byte[]> response = http.send(request, HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                log.debug("腾讯行情返回 HTTP {}，本次取价跳过", response.statusCode());
                return result;
            }
            return parseTencent(new String(response.body(), GBK));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return result;
        } catch (Exception e) {
            log.debug("腾讯行情获取失败，本次取价跳过：{}", e.toString());
            return result;
        }
    }

    /**
     * 腾讯行情文本格式：v_sh600519="1~贵州茅台~600519~1512.00~1514.02~...";
     * 索引 1 名称、2 代码、3 现价、4 昨收、31 涨跌额、32 涨跌幅。
     */
    private Map<String, Quote> parseTencent(String body) {
        Map<String, Quote> result = new HashMap<>();
        if (body == null || body.isEmpty()) {
            return result;
        }
        for (String line : body.split(";")) {
            String text = line.trim();
            int eq = text.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String key = text.substring(0, eq).trim();
            if (!key.startsWith("v_")) {
                continue;
            }
            String value = text.substring(eq + 1).trim();
            if (value.startsWith("\"")) {
                value = value.substring(1);
            }
            if (value.endsWith("\"")) {
                value = value.substring(0, value.length() - 1);
            }
            String[] f = value.split("~", -1);
            if (f.length < 5) {
                continue;
            }
            BigDecimal price = num(f[3]);
            BigDecimal prevClose = num(f[4]);
            if (price == null || price.signum() <= 0) {
                continue;
            }
            BigDecimal changePercent = f.length > 32 ? num(f[32]) : null;
            if (changePercent == null) {
                changePercent = changePercent(price, prevClose);
            }
            String tcKey = key.substring(2);
            result.put(tcKey, new Quote(plainCode(f[2], tcKey), f[1].trim(),
                    price, prevClose, changePercent, tcKey));
        }
        return result;
    }

    /** 腾讯代码列表：A 股/基金/可转债为 sh|sz|bj 前缀，港股 hk+5 位，美股 us+代码。 */
    static String tencentCode(String rawCode, String rawMarket) {
        String code = rawCode == null ? "" : rawCode.trim().toUpperCase(Locale.ROOT);
        String market = rawMarket == null ? "" : rawMarket.trim();
        if (code.isEmpty()) {
            return null;
        }
        if (code.contains(".")) {
            // 兼容 AAPL.OQ / 600519.SH 这类写法
            code = code.substring(0, code.indexOf('.'));
        }
        if ("港股".equals(market)) {
            return "hk" + pad(code, 5);
        }
        if ("美股".equals(market)) {
            return "us" + code;
        }
        if (code.matches("\\d{6}")) {
            if (code.startsWith("6") || code.startsWith("9") || code.startsWith("5")
                    || code.startsWith("11") || code.startsWith("13") || code.startsWith("20")) {
                return "sh" + code;
            }
            if (code.startsWith("4") || code.startsWith("8")) {
                return "bj" + code;
            }
            return "sz" + code;
        }
        return null;
    }

    private static String plainCode(String raw, String tencentKey) {
        String code = raw == null ? "" : raw.trim();
        if (code.isEmpty()) {
            return tencentKey.startsWith("hk") || tencentKey.startsWith("us")
                    ? tencentKey.substring(2) : tencentKey;
        }
        int dot = code.indexOf('.');
        return dot > 0 ? code.substring(0, dot) : code;
    }

    // ---------------- 东方财富兜底 ----------------

    private Optional<Quote> eastmoneyQuote(String code, String market) {
        for (String secid : secidCandidates(code, market)) {
            Map<String, Quote> fetched = eastmoneyQuery(List.of(secid));
            Quote quote = fetched.get(secid);
            if (valid(quote)) {
                return Optional.of(quote);
            }
        }
        return Optional.empty();
    }

    private Map<String, Quote> eastmoneyQuery(List<String> secids) {
        Map<String, Quote> result = new HashMap<>();
        if (secids.isEmpty()) {
            return result;
        }
        String url = EM_ENDPOINT
                + "?secids=" + String.join(",", secids)
                + "&fields=" + EM_FIELDS
                + "&fltt=2&invt=2";
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(REQUEST_TIMEOUT)
                    .header("User-Agent", "Mozilla/5.0 stock-ledger")
                    .header("Referer", "https://quote.eastmoney.com/")
                    .GET()
                    .build();
            HttpResponse<String> response = http.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                return result;
            }
            return parseEastmoney(response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return result;
        } catch (Exception e) {
            log.debug("东方财富行情获取失败，本次取价跳过：{}", e.toString());
            return result;
        }
    }

    private Map<String, Quote> parseEastmoney(String body) {
        Map<String, Quote> result = new HashMap<>();
        JsonNode root;
        try {
            root = json.readTree(body);
        } catch (Exception e) {
            return result;
        }
        JsonNode diff = root.path("data").path("diff");
        if (!diff.isArray()) {
            return result;
        }
        for (JsonNode node : diff) {
            String code = node.path("f12").asText("").trim();
            int mkt = node.path("f13").asInt(-1);
            if (code.isEmpty() || mkt < 0) {
                continue;
            }
            BigDecimal price = decimal(node.path("f2"));
            if (price == null || price.signum() <= 0) {
                continue;
            }
            BigDecimal prevClose = decimal(node.path("f18"));
            String secid = mkt + "." + code;
            result.put(secid, new Quote(code, node.path("f14").asText("").trim(),
                    price, prevClose, changePercent(price, prevClose), secid));
        }
        return result;
    }

    // ---------------- 通用工具 ----------------

    private static BigDecimal num(String text) {
        if (text == null) {
            return null;
        }
        String value = text.trim();
        if (value.isEmpty() || "-".equals(value) || "—".equals(value)) {
            return null;
        }
        try {
            return new BigDecimal(value);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static BigDecimal decimal(JsonNode node) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        if (node.isNumber()) {
            return node.decimalValue();
        }
        return num(node.asText(""));
    }

    /** 涨跌幅（%），保留 2 位小数；昨收缺失或为 0 时返回 null。 */
    private static BigDecimal changePercent(BigDecimal price, BigDecimal prevClose) {
        if (price == null || prevClose == null || prevClose.signum() <= 0) {
            return null;
        }
        return price.subtract(prevClose)
                .multiply(BigDecimal.valueOf(100))
                .divide(prevClose, 2, java.math.RoundingMode.HALF_UP);
    }

    private static boolean valid(Quote quote) {
        return quote != null && quote.price() != null && quote.price().signum() > 0;
    }

    /**
     * 东方财富 secid 候选列表：市场号.代码。
     *
     * <p>A 股 / 场内基金 / 可转债按代码前缀推断沪深；港股固定 116；美股无统一市场号，
     * 依次尝试 105（纳斯达克）、106 / 107（纽交所、美交所）。
     */
    static List<String> secidCandidates(String rawCode, String rawMarket) {
        String code = rawCode == null ? "" : rawCode.trim().toUpperCase(Locale.ROOT);
        String market = rawMarket == null ? "" : rawMarket.trim();
        if (code.isEmpty()) {
            return List.of();
        }
        if ("港股".equals(market)) {
            return List.of("116." + pad(code, 5));
        }
        if ("美股".equals(market)) {
            return List.of("105." + code, "106." + code, "107." + code);
        }
        if (code.matches("\\d{6}")) {
            return List.of(cnPrefix(code) + "." + code);
        }
        return List.of();
    }

    private static String cnPrefix(String code) {
        if (code.startsWith("6") || code.startsWith("9") || code.startsWith("5")
                || code.startsWith("110") || code.startsWith("111") || code.startsWith("113")
                || code.startsWith("118") || code.startsWith("132")) {
            return "1";
        }
        return "0";
    }

    private static String pad(String code, int length) {
        StringBuilder sb = new StringBuilder(code);
        while (sb.length() < length) {
            sb.insert(0, '0');
        }
        return sb.toString();
    }

    private Quote cacheGet(String key) {
        CacheEntry entry = cache.get(key);
        if (entry == null || entry.expired()) {
            return null;
        }
        return entry.value();
    }

    private void cachePut(String key, Quote quote) {
        cache.put(key, new CacheEntry(quote, System.currentTimeMillis() + CACHE_TTL_MILLIS));
    }

    private record CacheEntry(Quote value, long expireAt) {
        boolean expired() {
            return System.currentTimeMillis() > expireAt;
        }
    }
}
