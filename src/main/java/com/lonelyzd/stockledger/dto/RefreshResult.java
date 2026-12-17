package com.lonelyzd.stockledger.dto;

import java.util.List;

/**
 * 批量刷新现价的结果。
 *
 * @param total       参与刷新的持仓数
 * @param updated     成功取到行情的持仓数
 * @param failed      未能取到行情的持仓数（停牌、品种无公开行情、网络异常等）
 * @param failedCodes 未能取到行情的代码，便于前端提示
 * @param asOf        本次价格日期
 */
public record RefreshResult(
        int total,
        int updated,
        int failed,
        List<String> failedCodes,
        String asOf) {
}
