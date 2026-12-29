package com.lonelyzd.stockledger.dto;

import com.lonelyzd.stockledger.domain.Memo;

import java.util.List;

/**
 * 备忘录列表响应：当前账户下的全部备忘录（按状态与有效期排序由服务端给出）。
 */
public record MemoResponse(List<Memo> items) {
}
