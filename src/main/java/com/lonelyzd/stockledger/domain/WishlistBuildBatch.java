package com.lonelyzd.stockledger.domain;

import com.fasterxml.jackson.annotation.JsonIgnore;

import java.math.BigDecimal;

/**
 * 建仓规划中的一批买入计划。
 *
 * <ul>
 *   <li>{@code price}：触发价，现价不高于该价视为「已到价」，可执行；</li>
 *   <li>{@code amount}：计划金额（原币种）；只填 {@code quantity} 时按 触发价 × 股数 推算；</li>
 *   <li>{@code quantity}：计划股数（可选）；</li>
 *   <li>{@code status}：{@code pending} 待执行 / {@code done} 已执行；</li>
 *   <li>{@code executedPrice / executedQuantity / executedAt}：已执行批次的成交价、成交股数与执行日期；</li>
 *   <li>{@code note}：该批备注。</li>
 * </ul>
 *
 * <p>批次保存时按触发价从高到低排序，价高者先触发（第一批最先买入）。
 */
public record WishlistBuildBatch(
        BigDecimal price,
        BigDecimal amount,
        Integer quantity,
        String status,
        BigDecimal executedPrice,
        Integer executedQuantity,
        String executedAt,
        String note) {

    public static final String STATUS_PENDING = "pending";
    public static final String STATUS_DONE = "done";

    /** 方便判断状态；@JsonIgnore 避免序列化成 done 字段后再反序列化报未知字段。 */
    @JsonIgnore
    public boolean isDone() {
        return STATUS_DONE.equals(status);
    }
}
