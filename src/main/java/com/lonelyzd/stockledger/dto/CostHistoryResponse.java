package com.lonelyzd.stockledger.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * 单只股票的成本变动序列：每笔交易成交后重算一次持仓与每股成本，用于前端画折线图。
 * 口径与账户当前设置的成本口径一致（{@code costBasis} 回带给前端做文案），
 * 最后一个点 side=current，表示按全部交易与分红算出的当前值，保证与持仓列表一致。
 * 清仓状态下 costPerShare 为 null（没有「每股」概念），前端断线处理。
 */
public record CostHistoryResponse(
        long stockId,
        String code,
        String name,
        String currency,
        String costBasis,
        /** 当前现价，用于图上画一条参考线；未填现价时为 null */
        BigDecimal currentPrice,
        /** 交易笔数（不含末尾 current 点） */
        int tradeCount,
        String today,
        List<Point> points) {

    public record Point(
            String date,
            Long tradeId,
            /** buy / sell / current */
            String side,
            Long quantity,
            BigDecimal price,
            long positionAfter,
            BigDecimal costPerShare,
            /**
             * 较上一次每股成本的差价（4 位小数）：本次 costPerShare − 上一行 costPerShare。
             * 首笔交易、本次清仓（无每股成本）以及清仓后重新买入的首笔均为 null，与折线断开一致。
             */
            BigDecimal costPerShareDelta,
            BigDecimal costAmount,
            BigDecimal realizedPnl,
            boolean current) {
    }
}
