package com.lonelyzd.stockledger.web;

import com.lonelyzd.stockledger.dto.DividendCalendarResponse;
import com.lonelyzd.stockledger.dto.DividendCoverageResponse;
import com.lonelyzd.stockledger.dto.DividendDashboardResponse;
import com.lonelyzd.stockledger.dto.DividendForecastResponse;
import com.lonelyzd.stockledger.dto.DividendGoalRequest;
import com.lonelyzd.stockledger.dto.DividendTaxExemptionResponse;
import com.lonelyzd.stockledger.dto.HoldingsGroupResponse;
import com.lonelyzd.stockledger.service.DividendAnalyticsService;
import com.lonelyzd.stockledger.service.DividendCalendarService;
import com.lonelyzd.stockledger.service.DividendTaxExemptionService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 分红测算、分红覆盖、持仓分组三块的接口 */
@RestController
@RequestMapping("/api")
public class DividendAnalyticsController {

    private final DividendAnalyticsService service;
    private final DividendCalendarService calendarService;
    private final DividendTaxExemptionService taxExemptionService;

    public DividendAnalyticsController(DividendAnalyticsService service,
                                       DividendCalendarService calendarService,
                                       DividendTaxExemptionService taxExemptionService) {
        this.service = service;
        this.calendarService = calendarService;
        this.taxExemptionService = taxExemptionService;
    }

    /** 分红日历：某一年按到账月份铺开的分红记录与汇总，year 缺省为当年 */
    @GetMapping("/dividends/calendar")
    public DividendCalendarResponse calendar(@RequestAttribute("userId") long userId,
                                             @RequestParam(value = "year", required = false) Integer year) {
        return calendarService.calendar(userId, year);
    }

    /**
     * 分红税豁免：按 FIFO 批次逐笔还原持有期限，判断每次分红除权时各批股票的适用税率
     * （≤1 个月 20% / &gt;1 个月且 ≤1 年 10% / &gt;1 年免征），并给出当前可免税卖出的股数。
     */
    @GetMapping("/dividends/tax-exemption")
    public DividendTaxExemptionResponse taxExemption(@RequestAttribute("userId") long userId) {
        return taxExemptionService.taxExemption(userId);
    }

    /** 看板聚合：测算 + 覆盖 + 分组一次返回 */
    @GetMapping("/dividends/dashboard")
    public DividendDashboardResponse dashboard(@RequestAttribute("userId") long userId) {
        return service.dashboard(userId);
    }

    /** 年度分红测算 */
    @GetMapping("/dividends/forecast")
    public DividendForecastResponse forecast(@RequestAttribute("userId") long userId) {
        return service.forecast(userId);
    }

    /** 分红覆盖（含目标列表与点亮进度） */
    @GetMapping("/dividends/coverage")
    public DividendCoverageResponse coverage(@RequestAttribute("userId") long userId) {
        return service.coverage(userId);
    }

    @PostMapping("/dividends/goals")
    public Map<String, Object> createGoal(@RequestAttribute("userId") long userId,
                                        @Valid @RequestBody DividendGoalRequest req) {
        long id = service.createGoal(userId, req);
        return Map.of("id", id, "ok", true);
    }

    @PutMapping("/dividends/goals/{id}")
    public Map<String, Object> updateGoal(@RequestAttribute("userId") long userId,
                                          @PathVariable long id,
                                          @Valid @RequestBody DividendGoalRequest req) {
        service.updateGoal(userId, id, req);
        return Map.of("ok", true);
    }

    @DeleteMapping("/dividends/goals/{id}")
    public Map<String, Object> deleteGoal(@RequestAttribute("userId") long userId,
                                          @PathVariable long id) {
        service.deleteGoal(userId, id);
        return Map.of("ok", true);
    }

    /** 持仓分组聚合 */
    @GetMapping("/portfolio/groups")
    public HoldingsGroupResponse groups(@RequestAttribute("userId") long userId) {
        return service.groups(userId);
    }
}
