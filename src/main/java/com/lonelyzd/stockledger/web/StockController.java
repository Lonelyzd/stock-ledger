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
    public ResponseEntity<Map<String, Object>> create(@Valid @RequestBody StockRequest request) {
        long id = service.createStock(request);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("id", id));
    }

    @PutMapping("/{id}")
    public Map<String, Object> update(@PathVariable long id, @Valid @RequestBody StockRequest request) {
        service.updateStock(id, request);
        return Map.of("ok", true);
    }

    @PatchMapping("/{id}/price")
    public Map<String, Object> updatePrice(@PathVariable long id, @RequestBody PriceRequest request) {
        service.updatePrice(id, request);
        return Map.of("ok", true);
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@PathVariable long id) {
        service.deleteStock(id);
        return Map.of("ok", true);
    }
}
