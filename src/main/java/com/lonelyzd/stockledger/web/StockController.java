package com.lonelyzd.stockledger.web;

import com.lonelyzd.stockledger.dto.CostHistoryResponse;
import com.lonelyzd.stockledger.dto.PriceRequest;
import com.lonelyzd.stockledger.dto.Quote;
import com.lonelyzd.stockledger.dto.RefreshResult;
import com.lonelyzd.stockledger.dto.SimulateRequest;
import com.lonelyzd.stockledger.dto.SimulateResponse;
import com.lonelyzd.stockledger.dto.StockRequest;
import com.lonelyzd.stockledger.dto.StockSuggestion;
import com.lonelyzd.stockledger.dto.StockTargetsRequest;
import com.lonelyzd.stockledger.service.PortfolioService;
import com.lonelyzd.stockledger.service.QuoteService;
import com.lonelyzd.stockledger.service.StockLookupService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@RestController
@RequestMapping("/api/stocks")
public class StockController {

    private final PortfolioService service;
    private final StockLookupService lookupService;
    private final QuoteService quoteService;

    public StockController(PortfolioService service, StockLookupService lookupService, QuoteService quoteService) {
        this.service = service;
        this.lookupService = lookupService;
        this.quoteService = quoteService;
    }

    /**
     * 添加股票时的代码 / 名称联想。外部行情源不可用时返回空数组，前端退化为手工输入。
     */
    @GetMapping("/search")
    public Map<String, Object> search(@RequestAttribute("userId") long userId,
                                      @RequestParam("q") String keyword,
                                      @RequestParam(value = "limit", defaultValue = "10") int limit) {
        List<StockSuggestion> items = lookupService.search(keyword, limit);
        return Map.of("items", items);
    }

    /**
     * 单股成本变动序列，供持仓列表点击「每股成本」后画折线图。
     */
    @GetMapping("/{id}/cost-history")
    public CostHistoryResponse costHistory(@RequestAttribute("userId") long userId, @PathVariable long id) {
        return service.costHistory(userId, id);
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> create(@RequestAttribute("userId") long userId,
                                                      @Valid @RequestBody StockRequest request) {
        long id = service.createStock(userId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("id", id));
    }

    /**
     * 单个品种的实时行情预览，用于添加股票时自动填价。取不到行情时 available=false。
     */
    @GetMapping("/quote")
    public Map<String, Object> quote(@RequestAttribute("userId") long userId,
                                     @RequestParam("code") String code,
                                     @RequestParam(value = "market", defaultValue = "A股") String market) {
        Map<String, Object> body = new LinkedHashMap<>();
        Optional<Quote> quote = quoteService.quote(code, market);
        if (quote.isEmpty()) {
            body.put("available", false);
            return body;
        }
        Quote value = quote.get();
        body.put("available", true);
        body.put("code", value.code());
        body.put("name", value.name());
        body.put("price", value.price());
        body.put("prevClose", value.prevClose());
        body.put("changePercent", value.changePercent());
        return body;
    }

    /**
     * 一键刷新当前用户全部持仓现价，取不到行情的持仓保留原价。
     */
    @PostMapping("/refresh-prices")
    public RefreshResult refreshPrices(@RequestAttribute("userId") long userId) {
        return service.refreshPrices(userId);
    }

    @PutMapping("/{id}")
    public Map<String, Object> update(@RequestAttribute("userId") long userId, @PathVariable long id,
                                      @Valid @RequestBody StockRequest request) {
        service.updateStock(userId, id, request);
        return Map.of("ok", true);
    }

    /**
     * 模拟一笔加仓 / 减仓，返回模拟前后的持仓与成本，不写库。
     */
    @PostMapping("/{id}/simulate")
    public SimulateResponse simulate(@RequestAttribute("userId") long userId, @PathVariable long id,
                                     @Valid @RequestBody SimulateRequest request) {
        return service.simulateTrade(userId, id, request);
    }

    @PatchMapping("/{id}/price")
    public Map<String, Object> updatePrice(@RequestAttribute("userId") long userId, @PathVariable long id,
                                           @RequestBody PriceRequest request) {
        service.updatePrice(userId, id, request);
        return Map.of("ok", true);
    }

    /** 持仓列表里快速改分组，body 为 {"group": "养老仓"}，传空表示取消分组 */
    @PatchMapping("/{id}/group")
    public Map<String, Object> updateGroup(@RequestAttribute("userId") long userId, @PathVariable long id,
                                           @RequestBody(required = false) Map<String, String> body) {
        String group = body == null ? null : body.get("group");
        service.updateStockGroup(userId, id, group);
        return Map.of("ok", true);
    }

    /**
     * 持仓列表里快速设置止盈 / 止损，body 为 {"stopProfitPrice": 10.5, "stopLossPrice": 8,
     * "stopProfitRatio": 1.025, "stopLossRatio": 0.975}；每侧固定价与比例二选一，比例非空非 0 时以比例为准；
     * 传空或 0 表示清除该侧配置。
     */
    @PatchMapping("/{id}/targets")
    public Map<String, Object> updateTargets(@RequestAttribute("userId") long userId, @PathVariable long id,
                                             @Valid @RequestBody StockTargetsRequest request) {
        service.updateStockTargets(userId, id, request.stopProfitPrice(), request.stopLossPrice(),
                request.stopProfitRatio(), request.stopLossRatio());
        return Map.of("ok", true);
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@RequestAttribute("userId") long userId, @PathVariable long id) {
        service.deleteStock(userId, id);
        return Map.of("ok", true);
    }
}
