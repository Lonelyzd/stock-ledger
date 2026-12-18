package com.lonelyzd.stockledger.dto;

import com.lonelyzd.stockledger.domain.CostBasis;
import jakarta.validation.constraints.NotBlank;

/**
 * 成本口径设置请求：average / diluted / dilutedDividend。
 */
public record CostBasisRequest(@NotBlank(message = "成本口径不能为空") String costBasis) {

    public CostBasis toBasis() {
        return CostBasis.parse(costBasis);
    }
}
