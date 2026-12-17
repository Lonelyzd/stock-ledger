package com.lonelyzd.stockledger.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lonelyzd.stockledger.dto.StockSuggestion;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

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
import java.util.Set;

/**
 * 股票代码 / 名称联想。
 *
 * <p>数据来自东方财富的公开联想接口（支持代码、中文名、拼音首字母、英文名）。外部接口不可用、
 * 超时或被限流时一律降级为空结果，前端退化为纯手工填写，不影响记账主流程。
 */
@Service
public class StockLookupService {

    private static final Logger log = LoggerFactory.getLogger(StockLookupService.class);

    private static final String ENDPOINT = "https://searchapi.eastmoney.com/api/suggest/get";
    private static final String TOKEN = "D43BF722C8E33BDC906FB84D85E326E8";
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(3);
    private static final long CACHE_TTL_MILLIS = Duration.ofMinutes(10).toMillis();
    private static final int CACHE_MAX_ENTRIES = 400;

    /** 只保留账本里说得清的品种，指数、期货、外盘杂项等一律丢弃。 */
    private static final Set<String> ALLOWED_CLASSIFY = Set.of("AStock", "HK", "UsStock", "Fund", "Bond");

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

    public StockLookupService(ObjectMapper json) {
        this.json = json;
    }

    public List<StockSuggestion> search(String rawKeyword, int limit) {
        String keyword = rawKeyword == null ? "" : rawKeyword.trim();
        if (keyword.isEmpty() || keyword.length() > 32) {
            return List.of();
        }
        int size = Math.max(1, Math.min(limit, 20));
        String cacheKey = keyword.toLowerCase(Locale.ROOT) + "|" + size;

        CacheEntry cached = cache.get(cacheKey);
        if (cached != null && !cached.expired()) {
            return cached.value();
        }

        List<StockSuggestion> result = fetch(keyword, size);
        // 空结果也缓存，避免上游挂掉时每次输入都打一次网络
        cache.put(cacheKey, new CacheEntry(result, System.currentTimeMillis() + CACHE_TTL_MILLIS));
        return result;
    }

    private List<StockSuggestion> fetch(String keyword, int limit) {
        String url = ENDPOINT
                + "?input=" + URLEncoder.encode(keyword, StandardCharsets.UTF_8)
                + "&type=14&count=" + Math.min(limit * 2, 40)
                + "&token=" + TOKEN;
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(REQUEST_TIMEOUT)
                    .header("User-Agent", "Mozilla/5.0 stock-ledger")
                    .header("Referer", "https://quote.eastmoney.com/")
                    .GET()
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) {
                log.debug("股票联想接口返回 HTTP {}，降级为空结果", response.statusCode());
                return List.of();
            }
            return parse(response.body(), limit);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return List.of();
        } catch (Exception e) {
            log.debug("股票联想失败，降级为空结果：{}", e.toString());
            return List.of();
        }
    }

    private List<StockSuggestion> parse(String body, int limit) {
        JsonNode root;
        try {
            root = json.readTree(body);
        } catch (Exception e) {
            log.debug("股票联想响应无法解析：{}", e.toString());
            return List.of();
        }
        JsonNode data = root.path("QuotationCodeTable").path("Data");
        if (!data.isArray()) {
            return List.of();
        }
        List<StockSuggestion> list = new ArrayList<>();
        Set<String> seen = new java.util.HashSet<>();
        for (JsonNode node : data) {
            String classify = node.path("Classify").asText("");
            if (!ALLOWED_CLASSIFY.contains(classify)) {
                continue;
            }
            String code = node.path("Code").asText("").trim();
            String name = node.path("Name").asText("").trim();
            if (code.isEmpty() || name.isEmpty()) {
                continue;
            }
            String exchange = node.path("SecurityTypeName").asText("").trim();
            String market = marketOf(classify, exchange);
            String currency = currencyOf(node.path("MktNum").asText(""), classify, market);
            String dedupeKey = code + "|" + market;
            if (!seen.add(dedupeKey)) {
                continue;
            }
            list.add(new StockSuggestion(code, name, market, currency, exchange,
                    node.path("PinYin").asText("").trim()));
            if (list.size() >= limit) {
                break;
            }
        }
        return list;
    }

    private static String marketOf(String classify, String exchange) {
        return switch (classify) {
            case "AStock" -> "A股";
            case "HK" -> "港股";
            case "UsStock" -> "美股";
            case "Fund" -> "基金";
            case "Bond" -> "可转债";
            default -> "其他";
        };
    }

    private static String currencyOf(String mktNum, String classify, String market) {
        if ("港股".equals(market)) {
            return "HKD";
        }
        if ("美股".equals(market)) {
            return "USD";
        }
        return switch (mktNum) {
            case "116" -> "HKD";
            case "105", "106", "107" -> "USD";
            default -> "CNY";
        };
    }

    private record CacheEntry(List<StockSuggestion> value, long expireAt) {
        boolean expired() {
            return System.currentTimeMillis() > expireAt;
        }
    }
}
