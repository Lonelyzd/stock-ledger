package com.lonelyzd.stockledger.service;

import com.lonelyzd.stockledger.domain.UserSettings;
import com.lonelyzd.stockledger.dto.SettingsRequest;
import com.lonelyzd.stockledger.repo.UserSettingsRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * 用户级费用参数：读取（缺省回落默认值）、保存、按费率试算费用。
 * 费率单位统一为百分比，入库前不再换算。
 */
@Service
public class FeeSettingsService {

    /** A 股常见默认：佣金万 2.5（买卖各一档）、印花税 0.05%（仅卖出）、过户费万 0.1（双向）、最低佣金 5 元。 */
    public static final BigDecimal DEFAULT_BUY_RATE = new BigDecimal("0.025");
    public static final BigDecimal DEFAULT_SELL_RATE = new BigDecimal("0.025");
    public static final BigDecimal DEFAULT_STAMP_TAX_RATE = new BigDecimal("0.05");
    public static final BigDecimal DEFAULT_TRANSFER_FEE_RATE = new BigDecimal("0.001");
    public static final BigDecimal DEFAULT_MIN_COMMISSION = new BigDecimal("5");

    private static final BigDecimal HUNDRED = new BigDecimal("100");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final UserSettingsRepository repo;

    public FeeSettingsService(UserSettingsRepository repo) {
        this.repo = repo;
    }

    /** 未配置过的用户返回默认值，且不落库，避免注册时写额外数据。 */
    public UserSettings effective(long userId) {
        return repo.findByUserId(userId).orElseGet(() -> new UserSettings(userId,
                DEFAULT_BUY_RATE, DEFAULT_SELL_RATE, DEFAULT_STAMP_TAX_RATE,
                DEFAULT_TRANSFER_FEE_RATE, DEFAULT_MIN_COMMISSION, true));
    }

    public UserSettings save(long userId, SettingsRequest req) {
        repo.upsert(userId, req.buyCommissionRate(), req.sellCommissionRate(), req.stampTaxRate(),
                req.transferFeeRate(), req.minCommission(), req.autoFee(),
                LocalDateTime.now().format(DATE_TIME));
        return effective(userId);
    }

    /**
     * 按用户费率试算一笔成交的费用。
     *
     * @param side   买卖方向（buy / sell）
     * @param amount 成交金额（成交价 × 数量）
     */
    public FeeQuote quote(UserSettings settings, String side, BigDecimal amount) {
        BigDecimal turnover = amount == null ? BigDecimal.ZERO : amount;
        BigDecimal rate = "sell".equals(side) ? settings.sellCommissionRate() : settings.buyCommissionRate();
        BigDecimal commission = percentOf(turnover, rate);
        // 只有存在佣金费率时才套用最低佣金，避免「零佣金渠道」被强收 5 元
        if (rate != null && rate.signum() > 0 && settings.minCommission() != null
                && commission.compareTo(settings.minCommission()) < 0) {
            commission = settings.minCommission();
        }
        BigDecimal stampTax = "sell".equals(side) ? percentOf(turnover, settings.stampTaxRate()) : BigDecimal.ZERO;
        BigDecimal transferFee = percentOf(turnover, settings.transferFeeRate());
        return new FeeQuote(commission, stampTax, transferFee);
    }

    private static BigDecimal percentOf(BigDecimal amount, BigDecimal percent) {
        if (percent == null || percent.signum() == 0) {
            return BigDecimal.ZERO;
        }
        return amount.multiply(percent).divide(HUNDRED, 2, RoundingMode.HALF_UP);
    }

    /** 试算结果：佣金、印花税、过户费（过户费写入交易的「其他费用」）。 */
    public record FeeQuote(BigDecimal commission, BigDecimal stampTax, BigDecimal transferFee) {
    }
}
