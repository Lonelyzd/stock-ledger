package com.lonelyzd.stockledger.domain;

/**
 * 持仓成本口径（用户级设置，对全部市场生效）。
 *
 * <ul>
 *   <li>{@link #AVERAGE}：移动加权平均。卖出按当前均价结转成本并结算已实现盈亏，分红只计入收益，不冲减成本。</li>
 *   <li>{@link #DILUTED}：摊薄成本。卖出净收入直接冲减剩余总成本，持仓期间不结算已实现盈亏；
 *       每股成本 = 剩余总成本 / 剩余股数，回本后可为负。</li>
 *   <li>{@link #DILUTED_DIVIDEND}：分红摊薄。在摊薄成本基础上，累计分红净额也冲减剩余总成本。</li>
 * </ul>
 *
 * 三种口径下「合计盈亏」都等于现金口径（市值 + 累计卖出净收入 + 累计分红净额 - 累计买入支出），
 * 只是拆分方式不同：加权平均拆成「浮动 + 已实现 + 分红」，摊薄口径全部体现在浮动盈亏里。
 */
public enum CostBasis {

    AVERAGE("average", "加权平均"),
    DILUTED("diluted", "摊薄成本"),
    DILUTED_DIVIDEND("dilutedDividend", "分红摊薄");

    private final String code;
    private final String label;

    CostBasis(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public String code() {
        return code;
    }

    public String label() {
        return label;
    }

    /** 是否按「摊薄」方式处理卖出：卖出收入冲减成本，而不是按均价结转。 */
    public boolean diluted() {
        return this != AVERAGE;
    }

    /** 未知或空值统一回落为加权平均，保证老数据（无该字段）行为不变。 */
    public static CostBasis parse(String code) {
        if (code == null || code.isBlank()) {
            return AVERAGE;
        }
        String value = code.trim();
        for (CostBasis basis : values()) {
            if (basis.code.equalsIgnoreCase(value) || basis.name().equalsIgnoreCase(value)) {
                return basis;
            }
        }
        return AVERAGE;
    }
}
