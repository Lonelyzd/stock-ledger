package com.lonelyzd.stockledger.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * 新增 / 编辑备忘录的请求体。
 *
 * <p>方向 {@code side}：{@code buy} 买入 / {@code sell} 卖出；
 * 状态 {@code status}：{@code pending} 待办 / {@code done} 已完成 / {@code canceled} 已取消，
 * 新增时留空默认待办，编辑时留空保持原状态；
 * 有效期 {@code expireDate}：{@code YYYY-MM-DD}，留空表示长期有效。
 */
public record MemoRequest(
        @NotBlank(message = "股票代码不能为空")
        @Size(max = 32, message = "股票代码过长")
        String code,

        @NotBlank(message = "股票名称不能为空")
        @Size(max = 64, message = "股票名称过长")
        String name,

        @Size(max = 16, message = "市场字段过长")
        String market,

        @NotBlank(message = "买卖方向不能为空")
        String side,

        @NotNull(message = "目标价位不能为空")
        @DecimalMin(value = "0.000001", message = "目标价位必须大于 0")
        BigDecimal price,

        @Min(value = 1, message = "数量至少为 1 股")
        Long quantity,

        @Size(max = 10, message = "有效期格式应为 YYYY-MM-DD")
        String expireDate,

        @Size(max = 8, message = "状态字段过长")
        String status,

        @Size(max = 500, message = "备注过长")
        String note) {
}
