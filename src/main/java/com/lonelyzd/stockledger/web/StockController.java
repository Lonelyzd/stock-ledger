package com.lonelyzd.stockledger.web;

import com.lonelyzd.stockledger.dto.PriceRequest;
import com.lonelyzd.stockledger.dto.StockRequest;
import com.lonelyzd.stockledger.service.PortfolioService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/stocks")
public class StockController {

    private final PortfolioService service;

    public StockController(PortfolioService service) {
        this.service = service;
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
