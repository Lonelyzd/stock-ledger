package com.lonelyzd.stockledger.dto;

import java.util.List;

/**
 * 分红方案查询结果。available=false 时 message 会说明原因（不支持的市场、无数据、获取失败等），
 * 前端据此提示用户可以继续手动填写。
 */
public record DividendPlanResponse(
        boolean available,
        String code,
        String market,
        String message,
        List<DividendPlan> items) {
}
