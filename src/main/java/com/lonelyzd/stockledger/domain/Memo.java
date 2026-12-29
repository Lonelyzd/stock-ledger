package com.lonelyzd.stockledger.domain;

import java.math.BigDecimal;

/**
 * 备忘录中的一条记录：某只股票计划在什么价位买入或卖出。
 *
 * <p>{@code side} 取 {@code buy}（买入）或 {@code sell}（卖出）；{@code quantity} 可选；
 * {@code expireDate} 为 {@code YYYY-MM-DD}，为空表示长期有效；
 * {@code status} 取 {@code pending}（待办）/ {@code done}（已完成）/ {@code canceled}（已取消），
 * {@code doneAt} 仅在已完成时有值。备忘录不参与导入导出。
 */
public record Memo(
        Long id,
        String code,
        String name,
        String market,
        String side,
        BigDecimal price,
        Long quantity,
        String expireDate,
        String status,
        String note,
        String createdAt,
        String updatedAt,
        String doneAt) {
}
