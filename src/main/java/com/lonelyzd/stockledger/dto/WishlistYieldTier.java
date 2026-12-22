package com.lonelyzd.stockledger.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;

/**
 * 股息率网格的一档。
 *
 * <p>{@code yield} 为股息率百分数数值（5 = 5%），表示该档位的下限；
 * {@code action} 为 {@code buy}（高息区，标买入）/ {@code sell}（低息区，标卖出）/
 * {@code hold}（合理区，观察）；{@code label} 为自定义档位名称。
 *
 * <p>判定规则：档位按 yield 从低到高排列，当前股息率落在「不超过它的最高档位」；
 * 低于最低档位时按最低档位处理。
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record WishlistYieldTier(
        @JsonProperty("yield") BigDecimal yieldPct,
        @JsonProperty("action") String action,
        @JsonProperty("label") String label) {
}
