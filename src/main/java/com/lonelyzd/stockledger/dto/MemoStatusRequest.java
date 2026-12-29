package com.lonelyzd.stockledger.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 备忘录状态快捷切换请求体：{@code pending} / {@code done} / {@code canceled}。
 */
public record MemoStatusRequest(
        @NotBlank(message = "状态不能为空")
        String status) {
}
