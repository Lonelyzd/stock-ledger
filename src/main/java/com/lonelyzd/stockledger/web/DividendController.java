package com.lonelyzd.stockledger.web;

import com.lonelyzd.stockledger.dto.DividendPlanResponse;
import com.lonelyzd.stockledger.dto.DividendRequest;
import com.lonelyzd.stockledger.service.DividendPlanService;
import com.lonelyzd.stockledger.service.PortfolioService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/dividends")
public class DividendController {

    private final PortfolioService service;
    private final DividendPlanService planService;

    public DividendController(PortfolioService service, DividendPlanService planService) {
        this.service = service;
        this.planService = planService;
    }

    /**
     * 自动获取最近若干期分红方案，用于分红弹窗「自动获取」。
     * 只查询当前账户下的股票；不支持的市场或无数据时 available=false，前端回退手动填写。
     */
    @GetMapping("/plans")
    public DividendPlanResponse plans(@RequestAttribute("userId") long userId,
                                      @RequestParam("stockId") long stockId,
                                      @RequestParam(value = "limit", defaultValue = "8") Integer limit) {
        return planService.query(userId, stockId, limit);
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> create(@RequestAttribute("userId") long userId,
                                                      @Valid @RequestBody DividendRequest request) {
        long id = service.createDividend(userId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("id", id));
    }

    @PutMapping("/{id}")
    public Map<String, Object> update(@RequestAttribute("userId") long userId, @PathVariable long id,
                                      @Valid @RequestBody DividendRequest request) {
        service.updateDividend(userId, id, request);
        return Map.of("ok", true);
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@RequestAttribute("userId") long userId, @PathVariable long id) {
        service.deleteDividend(userId, id);
        return Map.of("ok", true);
    }
}
