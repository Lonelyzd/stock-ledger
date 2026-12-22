package com.lonelyzd.stockledger.web;

import com.lonelyzd.stockledger.domain.CostBasis;
import com.lonelyzd.stockledger.domain.UserSettings;
import com.lonelyzd.stockledger.dto.AnnualDividendTargetRequest;
import com.lonelyzd.stockledger.dto.CostBasisRequest;
import com.lonelyzd.stockledger.dto.SettingsRequest;
import com.lonelyzd.stockledger.repo.UserPrefsRepository;
import com.lonelyzd.stockledger.service.FeeSettingsService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/settings")
public class SettingsController {

    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final FeeSettingsService service;
    private final UserPrefsRepository userPrefs;

    public SettingsController(FeeSettingsService service, UserPrefsRepository userPrefs) {
        this.service = service;
        this.userPrefs = userPrefs;
    }

    /**
     * 不带 market：返回按市场分组的全部费率（含默认值与用户持仓涉及的市场）；
     * 带 market：只返回该市场的费率，便于单市场调用。
     */
    @GetMapping
    public Map<String, Object> get(@RequestAttribute("userId") long userId,
                                   @RequestParam(name = "market", required = false) String market) {
        if (market != null && !market.isBlank()) {
            return toMap(service.effective(userId, market));
        }
        Map<String, UserSettings> all = service.effectiveAll(userId);
        Map<String, Object> settings = new LinkedHashMap<>();
        all.forEach((marketName, value) -> settings.put(marketName, toMap(value)));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("defaultMarket", FeeSettingsService.DEFAULT_MARKET);
        body.put("markets", new ArrayList<>(all.keySet()));
        body.put("settings", settings);
        body.put("costBasis", userPrefs.costBasis(userId).code());
        body.put("annualDividendTarget", userPrefs.annualDividendTarget(userId));
        return body;
    }

    /** 请求体必须带 market，按 (user_id, market) 覆盖写入，同一市场不会重复。 */
    @PutMapping
    public Map<String, Object> save(@RequestAttribute("userId") long userId,
                                    @Valid @RequestBody SettingsRequest request) {
        return toMap(service.save(userId, request));
    }

    /** 成本口径为用户级设置，与市场无关；返回保存后的口径，便于前端直接回填。 */
    @PutMapping("/cost-basis")
    public Map<String, Object> saveCostBasis(@RequestAttribute("userId") long userId,
                                             @Valid @RequestBody CostBasisRequest request) {
        CostBasis basis = request.toBasis();
        userPrefs.saveCostBasis(userId, basis, LocalDateTime.now().format(TIMESTAMP));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("costBasis", basis.code());
        body.put("costBasisLabel", basis.label());
        return body;
    }

    /** 年度收息目标（人民币）：传 null 表示清除目标；返回保存后的目标值。 */
    @PutMapping("/annual-dividend-target")
    public Map<String, Object> saveAnnualDividendTarget(@RequestAttribute("userId") long userId,
                                                        @Valid @RequestBody AnnualDividendTargetRequest request) {
        BigDecimal target = request.annualDividendTarget();
        if (target != null) {
            if (target.signum() < 0) {
                throw new com.lonelyzd.stockledger.common.ApiException(400, "年度收息目标不能为负");
            }
            target = target.signum() == 0 ? null : target.setScale(2, RoundingMode.HALF_UP);
        }
        userPrefs.saveAnnualDividendTarget(userId, target, LocalDateTime.now().format(TIMESTAMP));
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("annualDividendTarget", target);
        return body;
    }

    private static Map<String, Object> toMap(UserSettings settings) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("market", settings.market());
        body.put("buyCommissionRate", settings.buyCommissionRate());
        body.put("sellCommissionRate", settings.sellCommissionRate());
        body.put("stampTaxRate", settings.stampTaxRate());
        body.put("transferFeeRate", settings.transferFeeRate());
        body.put("minCommission", settings.minCommission());
        body.put("autoFee", settings.autoFee());
        return body;
    }
}
