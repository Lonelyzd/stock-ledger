package com.lonelyzd.stockledger.dto;

import com.lonelyzd.stockledger.domain.WishlistTargetHistory;

import java.util.List;

/**
 * 心选目标变更留痕列表响应（按时间倒序）。
 */
public record WishlistHistoryResponse(List<WishlistTargetHistory> items) {
}
