package com.lonelyzd.stockledger.web;

import com.lonelyzd.stockledger.domain.UserSettings;
import com.lonelyzd.stockledger.dto.SettingsRequest;
import com.lonelyzd.stockledger.service.FeeSettingsService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

@RestController
@RequestMapping("/api/settings")
public class SettingsController {

    private final FeeSettingsService service;

    public SettingsController(FeeSettingsService service) {
        this.service = service;
    }

    @GetMapping
    public Map<String, Object> get(@RequestAttribute("userId") long userId) {
        return toMap(service.effective(userId));
    }

    @PutMapping
    public Map<String, Object> save(@RequestAttribute("userId") long userId,
                                    @Valid @RequestBody SettingsRequest request) {
        return toMap(service.save(userId, request));
    }

    private static Map<String, Object> toMap(UserSettings settings) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("buyCommissionRate", settings.buyCommissionRate());
        body.put("sellCommissionRate", settings.sellCommissionRate());
        body.put("stampTaxRate", settings.stampTaxRate());
        body.put("transferFeeRate", settings.transferFeeRate());
        body.put("minCommission", settings.minCommission());
        body.put("autoFee", settings.autoFee());
        return body;
    }
}
