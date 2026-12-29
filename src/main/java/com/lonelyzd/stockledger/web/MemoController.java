package com.lonelyzd.stockledger.web;

import com.lonelyzd.stockledger.dto.MemoRequest;
import com.lonelyzd.stockledger.dto.MemoResponse;
import com.lonelyzd.stockledger.dto.MemoStatusRequest;
import com.lonelyzd.stockledger.service.MemoService;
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
 * 备忘录接口。所有读写都绑定当前登录用户，账户之间互相隔离；备忘录不参与导入导出。
 */
@RestController
@RequestMapping("/api/memos")
public class MemoController {

    private final MemoService service;

    public MemoController(MemoService service) {
        this.service = service;
    }

    @GetMapping
    public MemoResponse list(@RequestAttribute("userId") long userId) {
        return service.list(userId);
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> create(@RequestAttribute("userId") long userId,
                                                      @Valid @RequestBody MemoRequest request) {
        long id = service.create(userId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of("id", id));
    }

    @PutMapping("/{id}")
    public Map<String, Object> update(@RequestAttribute("userId") long userId,
                                      @PathVariable long id,
                                      @Valid @RequestBody MemoRequest request) {
        service.update(userId, id, request);
        return Map.of("ok", true);
    }

    /** 状态快捷切换：待办 / 已完成 / 已取消 */
    @PatchMapping("/{id}/status")
    public Map<String, Object> updateStatus(@RequestAttribute("userId") long userId,
                                            @PathVariable long id,
                                            @Valid @RequestBody MemoStatusRequest request) {
        service.updateStatus(userId, id, request);
        return Map.of("ok", true);
    }

    @DeleteMapping("/{id}")
    public Map<String, Object> delete(@RequestAttribute("userId") long userId,
                                      @PathVariable long id) {
        service.delete(userId, id);
        return Map.of("ok", true);
    }
}
