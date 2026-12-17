package com.lonelyzd.stockledger.web;

import com.lonelyzd.stockledger.dto.PriceRequest;
import com.lonelyzd.stockledger.dto.StockRequest;
import com.lonelyzd.stockledger.dto.StockSuggestion;
import com.lonelyzd.stockledger.service.PortfolioService;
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

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/stocks")
public class StockController {

    private final PortfolioService service;
    private final StockLookupService lookupService;

    public StockController(PortfolioService service, StockLookupService lookupService) {
        this.service = service;
        this.lookupService = lookupService;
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

    @PostMapping
    public ResponseEntity<Map<String, Object>> create(@RequestAttribute("userId") long userId,
                                                      @Valid @RequestBody StockRequest request) {
        long id = service.createStock(userId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("id", id));
    }

    @PutMapping("/{id}")
    public Map<String, Object> update(@RequestAttribute("userId") long userId, @PathVariable long id,
                                      @Valid @RequestBody StockRequest request) {
        service.updateStock(userId, id, request);
        return Map.of("ok", true);
    }

    @PatchMapping("/{id}/price")
    public Map<String, Object> updatePrice(@RequestAttribute("userId") long userId, @PathVariable long id,
                                           @RequestBody PriceRequest request) {
        service.updatePrice(userId, id, request);
        return Map.of("ok", true);
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@RequestAttribute("userId") long userId, @PathVariable long id) {
        service.deleteStock(userId, id);
        return Map.of("ok", true);
    }
}
