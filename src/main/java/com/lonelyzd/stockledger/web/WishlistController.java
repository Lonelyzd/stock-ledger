package com.lonelyzd.stockledger.web;

import com.lonelyzd.stockledger.dto.PriceRequest;
import com.lonelyzd.stockledger.dto.RefreshResult;
import com.lonelyzd.stockledger.dto.WishlistBuildPlanRequest;
import com.lonelyzd.stockledger.dto.WishlistGridResponse;
import com.lonelyzd.stockledger.dto.WishlistHistoryResponse;
import com.lonelyzd.stockledger.dto.WishlistRequest;
import com.lonelyzd.stockledger.dto.WishlistResponse;
import com.lonelyzd.stockledger.dto.WishlistTargetRequest;
import com.lonelyzd.stockledger.dto.WishlistYieldGridRequest;
import com.lonelyzd.stockledger.service.WishlistService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 心选（自选列表）接口。所有读写都绑定当前登录用户，账户之间互相隔离。
 */
@RestController
@RequestMapping("/api/wishlist")
public class WishlistController {

    private final WishlistService service;

    public WishlistController(WishlistService service) {
        this.service = service;
    }

    @GetMapping
    public WishlistResponse list(@RequestAttribute("userId") long userId) {
        return service.list(userId);
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> create(@RequestAttribute("userId") long userId,
                                                      @Valid @RequestBody WishlistRequest request) {
        long id = service.create(userId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("id", id));
    }

    @PutMapping("/{id}")
    public Map<String, Object> update(@RequestAttribute("userId") long userId,
                                      @PathVariable long id,
                                      @Valid @RequestBody WishlistRequest request) {
        service.update(userId, id, request);
        return Map.of("ok", true);
    }

    @PatchMapping("/{id}/price")
    public Map<String, Object> updatePrice(@RequestAttribute("userId") long userId,
                                           @PathVariable long id,
                                           @RequestBody PriceRequest request) {
        service.updatePrice(userId, id, request);
        return Map.of("ok", true);
    }

    /** 列表内快速改分组（空串 / null 表示未分组） */
    @PatchMapping("/{id}/group")
    public Map<String, Object> updateGroup(@RequestAttribute("userId") long userId,
                                           @PathVariable long id,
                                           @RequestBody(required = false) Map<String, String> body) {
        service.updateGroup(userId, id, body == null ? null : body.get("group"));
        return Map.of("ok", true);
    }

    /** 快捷设置目标参数：按目标价 / 按目标股息率双模式，变化时自动留痕 */
    @PatchMapping("/{id}/target")
    public Map<String, Object> updateTarget(@RequestAttribute("userId") long userId,
                                            @PathVariable long id,
                                            @Valid @RequestBody WishlistTargetRequest request) {
        service.updateTarget(userId, id, request);
        return Map.of("ok", true);
    }

    /** 目标变更留痕，按时间倒序 */
    @GetMapping("/{id}/target-history")
    public WishlistHistoryResponse targetHistory(@RequestAttribute("userId") long userId,
                                                 @PathVariable long id) {
        return service.history(userId, id);
    }

    /** 全局股息率网格模板 */
    @GetMapping("/yield-grid")
    public WishlistGridResponse globalGrid(@RequestAttribute("userId") long userId) {
        return service.globalGrid(userId);
    }

    @PutMapping("/yield-grid")
    public WishlistGridResponse saveGlobalGrid(@RequestAttribute("userId") long userId,
                                               @RequestBody(required = false) WishlistYieldGridRequest request) {
        return service.saveGlobalGrid(userId, request);
    }

    /** 单股专属股息率网格；空数组表示清空、沿用全局模板 */
    @PutMapping("/{id}/yield-grid")
    public Map<String, Object> saveItemGrid(@RequestAttribute("userId") long userId,
                                            @PathVariable long id,
                                            @RequestBody(required = false) WishlistYieldGridRequest request) {
        service.saveItemGrid(userId, id, request);
        return Map.of("ok", true);
    }

    /** 建仓规划（整体覆盖）：总投入 + 最多 20 批买入档位与执行状态；空体或全空表示清空规划 */
    @PutMapping("/{id}/build-plan")
    public Map<String, Object> saveBuildPlan(@RequestAttribute("userId") long userId,
                                             @PathVariable long id,
                                             @RequestBody(required = false) WishlistBuildPlanRequest request) {
        service.saveBuildPlan(userId, id, request);
        return Map.of("ok", true);
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@RequestAttribute("userId") long userId, @PathVariable long id) {
        service.delete(userId, id);
        return Map.of("ok", true);
    }

    @PostMapping("/refresh-prices")
    public RefreshResult refreshPrices(@RequestAttribute("userId") long userId) {
        return service.refreshPrices(userId);
    }
}
