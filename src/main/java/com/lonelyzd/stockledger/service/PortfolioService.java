package com.lonelyzd.stockledger.service;

import com.lonelyzd.stockledger.common.ApiException;
import com.lonelyzd.stockledger.domain.CostBasis;
import com.lonelyzd.stockledger.domain.Dividend;
import com.lonelyzd.stockledger.domain.Stock;
import com.lonelyzd.stockledger.domain.Trade;
import com.lonelyzd.stockledger.domain.UserSettings;
import com.lonelyzd.stockledger.dto.CostHistoryResponse;
import com.lonelyzd.stockledger.dto.DividendRequest;
import com.lonelyzd.stockledger.dto.ImportPayload;
import com.lonelyzd.stockledger.dto.ImportResult;
import com.lonelyzd.stockledger.dto.PortfolioResponse;
import com.lonelyzd.stockledger.dto.PriceRequest;
import com.lonelyzd.stockledger.dto.Quote;
import com.lonelyzd.stockledger.dto.RefreshResult;
import com.lonelyzd.stockledger.dto.SimulateRequest;
import com.lonelyzd.stockledger.dto.SimulateResponse;
import com.lonelyzd.stockledger.dto.StockMetrics;
import com.lonelyzd.stockledger.dto.StockRequest;
import com.lonelyzd.stockledger.dto.Summary;
import com.lonelyzd.stockledger.dto.TradeRequest;
import com.lonelyzd.stockledger.repo.PortfolioRepository;
import com.lonelyzd.stockledger.repo.UserPrefsRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
public class PortfolioService {

    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final String SIDE_BUY = "buy";
    private static final String SIDE_SELL = "sell";
    private static final int MAX_TAGS = 8;
    private static final int MAX_TAG_LENGTH = 16;
    private static final String TAG_SEPARATOR = ",";
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final PortfolioRepository repo;
    private final QuoteService quoteService;
    private final FeeSettingsService feeSettings;
    private final UserPrefsRepository userPrefs;

    public PortfolioService(PortfolioRepository repo, QuoteService quoteService, FeeSettingsService feeSettings,
                            UserPrefsRepository userPrefs) {
        this.repo = repo;
        this.quoteService = quoteService;
        this.feeSettings = feeSettings;
        this.userPrefs = userPrefs;
    }

    // ==================== 查询与计算 ====================

    public PortfolioResponse buildPortfolio(long userId) {
        List<Stock> stocks = repo.findAllStocks(userId);
        List<Trade> trades = repo.findAllTrades(userId);
        List<Dividend> dividends = repo.findAllDividends(userId);

        Map<Long, List<Trade>> tradesByStock = trades.stream()
                .collect(Collectors.groupingBy(Trade::stockId));
        Map<Long, List<Dividend>> dividendsByStock = dividends.stream()
                .collect(Collectors.groupingBy(Dividend::stockId));

        List<StockMetrics> metrics = new ArrayList<>();
        CostBasis basis = userPrefs.costBasis(userId);
        for (Stock stock : stocks) {
            metrics.add(compute(stock,
                    tradesByStock.getOrDefault(stock.id(), List.of()),
                    dividendsByStock.getOrDefault(stock.id(), List.of()),
                    basis));
        }
        return new PortfolioResponse(metrics, summarize(metrics), trades, dividends, basis.code());
    }

    /**
     * 单股成本变动序列：逐笔重放交易，每笔成交后按账户当前成本口径重算持仓与每股成本。
     *
     * <p>实现上直接对交易前缀调用 {@link #compute}，因此与持仓列表用的是同一套算法，不会出现两套口径。
     * 分红按到账日（缺失时退回除权日）不晚于该笔交易日才计入，避免未来分红提前冲减历史成本；
     * 末尾追加一个 side=current 的点，按全部交易与分红计算，保证终点与持仓列表一致。
     */
    public CostHistoryResponse costHistory(long userId, long stockId) {
        Stock stock = requireStock(userId, stockId);
        List<Trade> trades = repo.findTradesByStock(userId, stockId);
        List<Dividend> dividends = new ArrayList<>(repo.findDividendsByStock(userId, stockId));
        dividends.sort(Comparator.comparing((Dividend d) -> {
            String date = effectiveDate(d);
            return date == null ? "" : date;
        }));
        CostBasis basis = userPrefs.costBasis(userId);

        List<CostHistoryResponse.Point> points = new ArrayList<>();
        List<Dividend> dividendPrefix = new ArrayList<>();
        /* 上一次的每股成本：较上一次的差价基准；清仓点没有成本，基准随之清零（曲线在此断开，重新买入从新起点计） */
        BigDecimal lastCostPerShare = null;
        int cursor = 0;
        for (int i = 0; i < trades.size(); i++) {
            Trade trade = trades.get(i);
            String tradeDate = blankToNull(trade.tradeDate());
            while (cursor < dividends.size()) {
                String payDate = effectiveDate(dividends.get(cursor));
                if (payDate == null || tradeDate == null || payDate.compareTo(tradeDate) <= 0) {
                    dividendPrefix.add(dividends.get(cursor));
                    cursor++;
                } else {
                    break;
                }
            }
            StockMetrics snapshot = compute(stock, trades.subList(0, i + 1), dividendPrefix, basis);
            BigDecimal costDelta = costPerShareDelta(snapshot.avgCost(), lastCostPerShare);
            lastCostPerShare = snapshot.avgCost();
            points.add(new CostHistoryResponse.Point(
                    tradeDate, trade.id(), trade.side(), trade.quantity(), trade.price(),
                    snapshot.quantity(), snapshot.avgCost(), costDelta, snapshot.costAmount(),
                    snapshot.realizedPnl(), false));
        }

        StockMetrics current = compute(stock, trades, dividends, basis);
        String today = LocalDate.now().toString();
        points.add(new CostHistoryResponse.Point(
                today, null, "current", null, null,
                current.quantity(), current.avgCost(), costPerShareDelta(current.avgCost(), lastCostPerShare),
                current.costAmount(), current.realizedPnl(), true));

        return new CostHistoryResponse(stock.id(), stock.code(), stock.name(), stock.currency(),
                basis.code(), normalizePrice(stock.currentPrice()), trades.size(), today, points);
    }

    /**
     * 本次每股成本较上一次的差价：任一为空时返回 null，否则保留 4 位小数。
     * 与模拟试算中的 {@code costPerShareDelta} 同口径，避免 0.0001 级别的变化被抹平。
     */
    private static BigDecimal costPerShareDelta(BigDecimal current, BigDecimal previous) {
        if (current == null || previous == null) {
            return null;
        }
        return current.subtract(previous).setScale(4, RoundingMode.HALF_UP);
    }

    /** 分红计入成本的时点：优先到账日，缺失时用除权日 */
    private static String effectiveDate(Dividend dividend) {
        String payDate = blankToNull(dividend.payDate());
        return payDate != null ? payDate : blankToNull(dividend.exDate());
    }

    /**
     * 按指定口径计算单只股票的持仓与收益。
     *
     * <p>加权平均：卖出按当前均价结转成本，已实现盈亏逐笔结算，分红只进收益。
     * <p>摊薄口径：卖出净收入直接冲减剩余总成本（成本可为负，表示已回本还多赚），持仓期间不结算已实现盈亏；
     * 清仓时把剩余的负成本一次性转为已实现盈亏。「分红摊薄」在此之上再用分红净额冲减成本。
     * 三种口径下的合计盈亏都等于现金口径：市值 + 累计卖出净收入 + 累计分红净额 - 累计买入支出。
     */
    private StockMetrics compute(Stock stock, List<Trade> trades, List<Dividend> dividends, CostBasis basis) {
        BigDecimal dividendGross = ZERO;
        BigDecimal dividendTax = ZERO;
        for (Dividend dividend : dividends) {
            dividendGross = dividendGross.add(
                    dividend.perShare().multiply(BigDecimal.valueOf(dividend.quantity())));
            dividendTax = dividendTax.add(nz(dividend.tax()));
        }
        BigDecimal dividendNet = dividendGross.subtract(dividendTax);

        BigDecimal qty = ZERO;
        BigDecimal cost = ZERO;
        /* 分红摊薄口径的累计成本：与概览选择的成本口径偏好无关，固定按「买入支出含费 − 卖出净收入 − 分红净额」滚动 */
        BigDecimal ddCost = ZERO;
        BigDecimal realized = ZERO;
        BigDecimal buyCash = ZERO;
        BigDecimal sellCash = ZERO;
        long sellQty = 0;
        BigDecimal sellGross = ZERO;
        String firstBuyDate = null;
        String closedDate = null;
        BigDecimal feeTotal = ZERO;
        BigDecimal commissionTotal = ZERO;
        BigDecimal stampTaxTotal = ZERO;
        BigDecimal otherFeeTotal = ZERO;

        for (Trade trade : trades) {
            BigDecimal tradeQty = BigDecimal.valueOf(trade.quantity());
            BigDecimal gross = trade.price().multiply(tradeQty);
            BigDecimal fee = nz(trade.commission()).add(nz(trade.stampTax())).add(nz(trade.otherFee()));
            feeTotal = feeTotal.add(fee);
            commissionTotal = commissionTotal.add(nz(trade.commission()));
            stampTaxTotal = stampTaxTotal.add(nz(trade.stampTax()));
            otherFeeTotal = otherFeeTotal.add(nz(trade.otherFee()));

            if (SIDE_BUY.equals(trade.side())) {
                buyCash = buyCash.add(gross).add(fee);
                cost = cost.add(gross).add(fee);
                ddCost = ddCost.add(gross).add(fee);
                qty = qty.add(tradeQty);
                String tradeDay = blankToNull(trade.tradeDate());
                if (tradeDay != null && (firstBuyDate == null || tradeDay.compareTo(firstBuyDate) < 0)) {
                    firstBuyDate = tradeDay;
                }
                closedDate = null;
            } else {
                BigDecimal sellNet = gross.subtract(fee);
                sellCash = sellCash.add(sellNet);
                sellQty += trade.quantity();
                sellGross = sellGross.add(gross);
                ddCost = ddCost.subtract(sellNet);
                if (basis.diluted()) {
                    /* 摊薄口径：卖出视为成本回收，不产生已实现盈亏 */
                    cost = cost.subtract(sellNet);
                } else {
                    BigDecimal avg = qty.signum() > 0
                            ? cost.divide(qty, 10, RoundingMode.HALF_UP)
                            : ZERO;
                    BigDecimal costOut = avg.multiply(tradeQty);
                    realized = realized.add(sellNet).subtract(costOut);
                    cost = cost.subtract(costOut);
                }
                qty = qty.subtract(tradeQty);
                if (qty.signum() <= 0) {
                    qty = ZERO;
                    ddCost = ZERO;
                    /* 本轮卖出把持仓卖到 0（或超出）：记为清仓日期，供「已清仓」列表展示持有天数 */
                    String tradeDay = blankToNull(trade.tradeDate());
                    if (tradeDay != null) {
                        closedDate = tradeDay;
                    }
                    if (basis.diluted() && cost.signum() != 0) {
                        /* 清仓后成本无处摊，剩余负成本即本轮实际盈利，转入已实现盈亏 */
                        realized = realized.add(cost.negate());
                    }
                    cost = ZERO;
                }
            }
        }

        if (basis == CostBasis.DILUTED_DIVIDEND) {
            if (qty.signum() > 0) {
                cost = cost.subtract(dividendNet);
            } else {
                /* 空仓收到的分红直接进已实现盈亏，避免只挂在成本上 */
                realized = realized.add(dividendNet);
            }
        }

        boolean priceMissing = false;
        BigDecimal marketValue;
        BigDecimal unrealized;
        if (qty.signum() > 0) {
            if (stock.currentPrice() == null) {
                priceMissing = true;
                marketValue = cost;
            } else {
                marketValue = stock.currentPrice().multiply(qty);
            }
            unrealized = marketValue.subtract(cost);
        } else {
            marketValue = ZERO;
            unrealized = ZERO;
        }

        /* 分红摊薄口径下分红已在成本里体现，再加一次会重复计算 */
        BigDecimal total = realized.add(unrealized)
                .add(basis == CostBasis.DILUTED_DIVIDEND ? ZERO : dividendNet);
        BigDecimal returnRate = buyCash.signum() > 0
                ? total.divide(buyCash, 6, RoundingMode.HALF_UP)
                : null;

        /* 分红回本进度只看现金进出，与成本口径无关：净投入 = 买入花销 − 卖出回收 */
        BigDecimal netInvest = buyCash.subtract(sellCash);
        BigDecimal dividendPayback = paybackRatio(netInvest, dividendNet);

        /* 止盈止损：只做持仓提示，不影响盈亏核算；现价为 0（缺失）时不计算距离。
         * 每侧两种方式二选一：固定金额，或按「分红摊薄每股成本 × 比例」换算生效目标价。 */
        BigDecimal currentPrice = normalizePrice(stock.currentPrice());
        BigDecimal stopProfitRatio = storedStopRatio(stock.stopProfitRatio());
        BigDecimal stopLossRatio = storedStopRatio(stock.stopLossRatio());
        boolean open = qty.signum() > 0;
        /* 分红摊薄每股成本 = (累计买入支出含费 − 累计卖出净收入 − 累计分红净额) ÷ 持股数，与成本口径偏好无关 */
        BigDecimal dilutedDividendCost = open
                ? ddCost.subtract(dividendNet).divide(qty, 4, RoundingMode.HALF_UP)
                : null;
        BigDecimal stopProfit = resolveStopTarget(stopProfitRatio, dilutedDividendCost, stock.stopProfitPrice());
        BigDecimal stopLoss = resolveStopTarget(stopLossRatio, dilutedDividendCost, stock.stopLossPrice());

        boolean priceValid = open && currentPrice != null && currentPrice.signum() > 0;
        BigDecimal stopProfitDistance = priceValid && stopProfit != null
                ? stopProfit.subtract(currentPrice).divide(currentPrice, 6, RoundingMode.HALF_UP)
                : null;
        BigDecimal stopLossDistance = priceValid && stopLoss != null
                ? stopLoss.subtract(currentPrice).divide(currentPrice, 6, RoundingMode.HALF_UP)
                : null;
        boolean stopProfitHit = priceValid && stopProfit != null && currentPrice.compareTo(stopProfit) >= 0;
        boolean stopLossHit = priceValid && stopLoss != null && currentPrice.compareTo(stopLoss) <= 0;

        /* 已清仓专属指标：清仓日期、持有天数（清仓日 − 首次买入日），以及累计卖出均价 */
        String closedDay = open ? null : closedDate;
        Integer holdingDays = closedDay == null || firstBuyDate == null ? null : daysBetween(firstBuyDate, closedDay);
        BigDecimal avgSellPrice = sellQty > 0
                ? sellGross.divide(BigDecimal.valueOf(sellQty), 4, RoundingMode.HALF_UP)
                : null;

        return new StockMetrics(
                stock.id(),
                stock.code(),
                stock.name(),
                stock.market(),
                stock.currency(),
                splitTags(stock.tags()),
                currentPrice,
                stock.priceDate(),
                qty.longValue(),
                qty.signum() > 0 ? cost.divide(qty, 4, RoundingMode.HALF_UP) : null,
                money(cost),
                money(marketValue),
                priceMissing,
                money(realized),
                money(dividendGross),
                money(dividendTax),
                money(dividendNet),
                money(unrealized),
                money(total),
                money(buyCash),
                money(sellCash),
                money(feeTotal),
                money(commissionTotal),
                money(stampTaxTotal),
                money(otherFeeTotal),
                money(netInvest),
                dividendPayback,
                returnRate,
                open,
                trades.size(),
                dividends.size(),
                blankToNull(stock.group()),
                normalizeDps(stock.dps()),
                stopProfit,
                stopLoss,
                stopProfitDistance,
                stopLossDistance,
                stopProfitHit,
                stopLossHit,
                firstBuyDate,
                closedDay,
                holdingDays,
                avgSellPrice,
                stopProfitRatio,
                stopLossRatio,
                dilutedDividendCost);
    }

    /** 两个 YYYY-MM-DD 日期之间相差的自然日数；解析失败返回 null */
    private static Integer daysBetween(String from, String to) {
        try {
            return (int) ChronoUnit.DAYS.between(LocalDate.parse(from.trim()), LocalDate.parse(to.trim()));
        } catch (DateTimeParseException ex) {
            return null;
        }
    }

    /**
     * 分红回本进度 = 累计分红净额 ÷ 净投入。
     *
     * <p>净投入 = 买入花销（含费用）− 卖出回收（已扣费用），只统计现金进出，与成本口径无关。
     * 净投入 ≤ 0 时（卖出已收回全部投入或没有投入）分母无意义，返回 null，由前端显示为「已回本 / —」。
     * 分红用税后净额，与账本里「分红净额」口径一致。
     */
    static BigDecimal paybackRatio(BigDecimal netInvest, BigDecimal dividendNet) {
        if (netInvest == null || netInvest.signum() <= 0) {
            return null;
        }
        BigDecimal dividend = dividendNet == null ? ZERO : dividendNet;
        return dividend.divide(netInvest, 6, RoundingMode.HALF_UP);
    }

    private List<Summary> summarize(List<StockMetrics> metrics) {
        Map<String, Acc> accs = new LinkedHashMap<>();
        for (StockMetrics m : metrics) {
            Acc acc = accs.computeIfAbsent(m.currency(), c -> new Acc());
            acc.stockCount++;
            if (m.hasOpenPosition()) {
                acc.positionCount++;
            }
            if (m.priceMissing()) {
                acc.priceMissingCount++;
            }
            acc.marketValue = acc.marketValue.add(m.marketValue());
            acc.costAmount = acc.costAmount.add(m.costAmount());
            acc.unrealized = acc.unrealized.add(m.unrealizedPnl());
            acc.realized = acc.realized.add(m.realizedPnl());
            acc.dividendGross = acc.dividendGross.add(m.dividendGross());
            acc.dividendTax = acc.dividendTax.add(m.dividendTax());
            acc.dividendNet = acc.dividendNet.add(m.dividendNet());
            acc.total = acc.total.add(m.totalPnl());
            acc.buyCash = acc.buyCash.add(m.buyCash());
            acc.sellCash = acc.sellCash.add(m.sellCash());
            acc.feeTotal = acc.feeTotal.add(m.feeTotal());
            acc.commissionTotal = acc.commissionTotal.add(m.commissionTotal());
            acc.stampTaxTotal = acc.stampTaxTotal.add(m.stampTaxTotal());
            acc.otherFeeTotal = acc.otherFeeTotal.add(m.otherFeeTotal());
            acc.netInvest = acc.netInvest.add(m.netInvest());
        }

        List<Summary> result = new ArrayList<>();
        accs.forEach((currency, acc) -> {
            BigDecimal rate = acc.buyCash.signum() > 0
                    ? acc.total.divide(acc.buyCash, 6, RoundingMode.HALF_UP)
                    : null;
            result.add(new Summary(currency, money(acc.marketValue), money(acc.costAmount),
                    money(acc.unrealized), money(acc.realized), money(acc.dividendGross),
                    money(acc.dividendTax), money(acc.dividendNet), money(acc.total),
                    money(acc.buyCash), money(acc.sellCash), money(acc.feeTotal),
                    money(acc.commissionTotal), money(acc.stampTaxTotal), money(acc.otherFeeTotal),
                    money(acc.netInvest), paybackRatio(acc.netInvest, acc.dividendNet), rate,
                    acc.positionCount, acc.stockCount, acc.priceMissingCount));
        });
        return result;
    }

    private static final class Acc {
        BigDecimal marketValue = ZERO;
        BigDecimal costAmount = ZERO;
        BigDecimal unrealized = ZERO;
        BigDecimal realized = ZERO;
        BigDecimal dividendGross = ZERO;
        BigDecimal dividendTax = ZERO;
        BigDecimal dividendNet = ZERO;
        BigDecimal total = ZERO;
        BigDecimal buyCash = ZERO;
        BigDecimal sellCash = ZERO;
        BigDecimal feeTotal = ZERO;
        BigDecimal commissionTotal = ZERO;
        BigDecimal stampTaxTotal = ZERO;
        BigDecimal otherFeeTotal = ZERO;
        BigDecimal netInvest = ZERO;
        int positionCount;
        int stockCount;
        int priceMissingCount;
    }

    // ==================== 股票 ====================

    @Transactional
    public long createStock(long userId, StockRequest req) {
        String code = req.code().trim();
        String name = req.name().trim();
        String market = blankToDefault(req.market(), "A股");
        String currency = blankToDefault(req.currency(), "CNY");

        if (repo.findStockByCodeAndMarket(userId, code, market).isPresent()) {
            throw new ApiException("该股票已存在（代码 + 市场重复）");
        }

        BigDecimal price = req.currentPrice();
        String priceDate = blankToNull(req.priceDate());
        if (price == null) {
            // 未填现价时自动取一次行情，取不到就留空，等用户在列表里刷新
            Optional<Quote> quote = quoteService.quote(code, market);
            if (quote.isPresent()) {
                price = normalizePrice(quote.get().price());
                priceDate = today();
            }
        }
        if (price != null && priceDate == null) {
            priceDate = today();
        }
        if (price == null) {
            priceDate = null;
        }
        checkDate(priceDate, "价格日期", false);

        StopTarget profitTarget = normalizeStopTarget(req.stopProfitPrice(), req.stopProfitRatio(), "止盈");
        StopTarget lossTarget = normalizeStopTarget(req.stopLossPrice(), req.stopLossRatio(), "止损");
        return repo.insertStock(userId, code, name, market, currency, price, priceDate,
                blankToNull(req.note()), joinTags(req.tags()), normalizeGroup(req.group()),
                normalizeDps(req.dps()), now(),
                profitTarget.fixedPrice(), lossTarget.fixedPrice(),
                profitTarget.ratio(), lossTarget.ratio());
    }

    @Transactional
    public void updateStock(long userId, long id, StockRequest req) {
        Stock existing = requireStock(userId, id);
        String code = req.code().trim();
        String name = req.name().trim();
        String market = blankToDefault(req.market(), "A股");
        String currency = blankToDefault(req.currency(), "CNY");

        repo.findStockByCodeAndMarket(userId, code, market).ifPresent(other -> {
            if (!other.id().equals(existing.id())) {
                throw new ApiException("该股票已存在（代码 + 市场重复）");
            }
        });

        BigDecimal price = req.currentPrice();
        String priceDate = blankToNull(req.priceDate());
        if (price != null && priceDate == null) {
            priceDate = today();
        }
        if (price == null) {
            priceDate = null;
        }
        checkDate(priceDate, "价格日期", false);

        StopTarget profitTarget = normalizeStopTarget(req.stopProfitPrice(), req.stopProfitRatio(), "止盈");
        StopTarget lossTarget = normalizeStopTarget(req.stopLossPrice(), req.stopLossRatio(), "止损");
        int updated = repo.updateStock(userId, id, code, name, market, currency, price, priceDate,
                blankToNull(req.note()), joinTags(req.tags()), normalizeGroup(req.group()),
                normalizeDps(req.dps()),
                profitTarget.fixedPrice(), lossTarget.fixedPrice(),
                profitTarget.ratio(), lossTarget.ratio());
        if (updated == 0) {
            throw new ApiException(404, "股票不存在");
        }
    }

    /** 持仓列表里快速改止盈止损配置，不动其它字段；传 null 或 0 表示清除对应侧 */
    @Transactional
    public void updateStockTargets(long userId, long id, BigDecimal stopProfitPrice, BigDecimal stopLossPrice) {
        updateStockTargets(userId, id, stopProfitPrice, stopLossPrice, null, null);
    }

    /** 持仓列表里快速改止盈止损配置（固定金额与成本比例二选一），不动其它字段 */
    @Transactional
    public void updateStockTargets(long userId, long id, BigDecimal stopProfitPrice, BigDecimal stopLossPrice,
                                   BigDecimal stopProfitRatio, BigDecimal stopLossRatio) {
        requireStock(userId, id);
        StopTarget profitTarget = normalizeStopTarget(stopProfitPrice, stopProfitRatio, "止盈");
        StopTarget lossTarget = normalizeStopTarget(stopLossPrice, stopLossRatio, "止损");
        if (repo.updateStockTargets(userId, id,
                profitTarget.fixedPrice(), lossTarget.fixedPrice(),
                profitTarget.ratio(), lossTarget.ratio()) == 0) {
            throw new ApiException(404, "股票不存在");
        }
    }

    /** 持仓列表里快速改分组，不动其它字段 */
    @Transactional
    public void updateStockGroup(long userId, long id, String group) {
        requireStock(userId, id);
        if (repo.updateStockGroup(userId, id, normalizeGroup(group)) == 0) {
            throw new ApiException(404, "股票不存在");
        }
    }

    @Transactional
    public void updatePrice(long userId, long id, PriceRequest req) {
        requireStock(userId, id);
        String priceDate = blankToNull(req.priceDate());
        if (req.price() != null && priceDate == null) {
            priceDate = today();
        }
        if (req.price() == null) {
            priceDate = null;
        }
        checkDate(priceDate, "价格日期", false);
        repo.updateStockPrice(userId, id, req.price(), priceDate);
    }

    /**
     * 批量刷新当前用户全部持仓的现价。取不到行情的持仓保留原价，只统计不报错。
     */
    @Transactional
    public RefreshResult refreshPrices(long userId) {
        List<Stock> stocks = repo.findAllStocks(userId);
        if (stocks.isEmpty()) {
            return new RefreshResult(0, 0, 0, List.of(), today());
        }
        Map<Long, Quote> quotes = quoteService.fetch(stocks);
        String day = today();
        int updated = 0;
        List<String> failed = new ArrayList<>();
        for (Stock stock : stocks) {
            Quote quote = quotes.get(stock.id());
            if (quote == null || quote.price() == null || quote.price().signum() <= 0) {
                failed.add(stock.code());
                continue;
            }
            BigDecimal price = normalizePrice(quote.price());
            boolean unchanged = stock.currentPrice() != null
                    && stock.currentPrice().compareTo(price) == 0
                    && day.equals(stock.priceDate());
            if (!unchanged) {
                repo.updateStockPrice(userId, stock.id(), price, day);
            }
            updated++;
        }
        return new RefreshResult(stocks.size(), updated, failed.size(), List.copyOf(failed), day);
    }

    // ==================== 模拟加仓 / 减仓 ====================

    /**
     * 模拟一笔买入或卖出，返回成交前后的持仓快照，不落库。
     * 费用口径与真实下单一致：未填费用时按账户对应市场的费率试算，关闭自动算费时按 0 计。
     */
    @Transactional(readOnly = true)
    public SimulateResponse simulateTrade(long userId, long stockId, SimulateRequest req) {
        Stock stock = requireStock(userId, stockId);
        String side = normalizeSide(req.side());
        long simQty = req.quantity();
        if (simQty < 1) {
            throw new ApiException("数量至少为 1 股");
        }

        List<Trade> trades = repo.findTradesByStock(userId, stockId);
        CostBasis basis = userPrefs.costBasis(userId);
        StockMetrics before = compute(stock, trades, List.of(), basis);
        if (SIDE_SELL.equals(side) && simQty > before.quantity()) {
            throw new ApiException("卖出数量不能超过当前持仓 " + before.quantity() + " 股");
        }

        BigDecimal price = req.price();
        BigDecimal amount = price.multiply(BigDecimal.valueOf(simQty));
        FeeSettingsService.FeeQuote fee = resolveSimulatedFee(userId, req, side, stock.market(), amount);

        List<Trade> simulated = new ArrayList<>(trades);
        simulated.add(new Trade(null, stockId, today(), side, price, simQty,
                fee.commission(), fee.stampTax(), fee.transferFee(), "模拟", null));
        StockMetrics after = compute(stock, simulated, List.of(), basis);

        BigDecimal feeTotal = nz(fee.commission()).add(nz(fee.stampTax())).add(nz(fee.transferFee()));
        BigDecimal avgCostDelta = after.avgCost() == null || before.avgCost() == null
                ? null
                : money(after.avgCost().subtract(before.avgCost()));
        /* 每股成本变化（已扣本笔手续费）：两端口径一致，差值保留 4 位小数，避免 0.00 级别的变化被抹平 */
        BigDecimal costPerShareDelta = after.avgCost() == null || before.avgCost() == null
                ? null
                : after.avgCost().subtract(before.avgCost()).setScale(4, RoundingMode.HALF_UP);
        /* 本笔手续费本身对每股成本的影响：同一笔模拟交易按 0 费用再算一次，与含费结果相减。
           买入（费用计入成本抬高成本）与摊薄口径卖出（费用冲减净收入）均自然适配，加权平均口径卖出为 0.0000。 */
        List<Trade> noFeeSimulated = new ArrayList<>(trades);
        noFeeSimulated.add(new Trade(null, stockId, today(), side, price, simQty, ZERO, ZERO, ZERO, "模拟", null));
        StockMetrics noFeeAfter = compute(stock, noFeeSimulated, List.of(), basis);
        BigDecimal feeCostImpact = after.avgCost() == null || noFeeAfter.avgCost() == null
                ? null
                : after.avgCost().subtract(noFeeAfter.avgCost()).setScale(4, RoundingMode.HALF_UP);
        return new SimulateResponse(
                side, normalizePrice(price), simQty, money(amount),
                money(fee.commission()), money(fee.stampTax()), money(fee.transferFee()), money(feeTotal),
                snapshot(before), snapshot(after),
                avgCostDelta,
                costPerShareDelta,
                feeCostImpact,
                money(after.marketValue().subtract(before.marketValue())),
                money(after.realizedPnl().subtract(before.realizedPnl())));
    }

    private FeeSettingsService.FeeQuote resolveSimulatedFee(long userId, SimulateRequest req, String side,
                                                            String stockMarket, BigDecimal amount) {
        boolean manual = req.commission() != null || req.stampTax() != null || req.otherFee() != null;
        if (manual) {
            return new FeeSettingsService.FeeQuote(nz(req.commission()), nz(req.stampTax()), nz(req.otherFee()));
        }
        UserSettings settings = feeSettings.effective(userId, stockMarket);
        if (!settings.autoFee()) {
            return new FeeSettingsService.FeeQuote(ZERO, ZERO, ZERO);
        }
        return feeSettings.quote(settings, side, amount, stockMarket);
    }

    private static SimulateResponse.Snapshot snapshot(StockMetrics metrics) {
        return new SimulateResponse.Snapshot(metrics.quantity(), metrics.avgCost(), metrics.costAmount(),
                metrics.marketValue(), metrics.unrealizedPnl(), metrics.realizedPnl());
    }

    /** 行情价格统一保留 4 位小数并去掉多余的零，避免 1E+3 之类的科学计数写法入库；未填现价时原样返回 null。 */
    private static BigDecimal normalizePrice(BigDecimal price) {
        if (price == null) {
            return null;
        }
        return new BigDecimal(price.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString());
    }

    @Transactional
    public void deleteStock(long userId, long id) {
        requireStock(userId, id);
        repo.deleteStock(userId, id);
    }

    // ==================== 交易 ====================

    @Transactional
    public long createTrade(long userId, TradeRequest req) {
        Stock stock = requireStock(userId, req.stockId());
        String side = normalizeSide(req.side());
        checkDate(req.tradeDate(), "成交日期", true);

        FeeSettingsService.FeeQuote fee = resolveFee(userId, req, side, stock.market());
        long id = repo.insertTrade(req.stockId(), req.tradeDate().trim(), side, req.price(),
                req.quantity(), fee.commission(), fee.stampTax(), fee.transferFee(),
                blankToNull(req.note()), now());
        validatePosition(userId, req.stockId());
        return id;
    }

    @Transactional
    public void updateTrade(long userId, long id, TradeRequest req) {
        Trade existing = repo.findTrade(userId, id)
                .orElseThrow(() -> new ApiException(404, "交易记录不存在"));
        Stock stock = requireStock(userId, req.stockId());
        String side = normalizeSide(req.side());
        checkDate(req.tradeDate(), "成交日期", true);

        FeeSettingsService.FeeQuote fee = resolveFee(userId, req, side, stock.market());
        int updated = repo.updateTrade(userId, id, req.stockId(), req.tradeDate().trim(), side, req.price(),
                req.quantity(), fee.commission(), fee.stampTax(), fee.transferFee(),
                blankToNull(req.note()));
        if (updated == 0) {
            throw new ApiException(404, "交易记录不存在");
        }
        validatePosition(userId, req.stockId());
        if (!existing.stockId().equals(req.stockId())) {
            validatePosition(userId, existing.stockId());
        }
    }

    @Transactional
    public void deleteTrade(long userId, long id) {
        repo.findTrade(userId, id).orElseThrow(() -> new ApiException(404, "交易记录不存在"));
        repo.deleteTrade(userId, id);
    }

    /**
     * 费用解析：任一费用未填写且账户开启了自动算费时，按「股票所属市场」的费率试算后补齐；
     * 已填写的费用（手动录入或编辑回显）一律以填写值为准，便于个别券商的实际扣费为准。
     *
     * @param stockMarket 股票所属市场，决定使用哪一组费率（ETF/基金与股票彼此独立）
     */
    private FeeSettingsService.FeeQuote resolveFee(long userId, TradeRequest req, String side, String stockMarket) {
        boolean missing = req.commission() == null || req.stampTax() == null || req.otherFee() == null;
        if (!missing) {
            return new FeeSettingsService.FeeQuote(nz(req.commission()), nz(req.stampTax()), nz(req.otherFee()));
        }
        UserSettings settings = feeSettings.effective(userId, stockMarket);
        if (!settings.autoFee()) {
            return new FeeSettingsService.FeeQuote(nz(req.commission()), nz(req.stampTax()), nz(req.otherFee()));
        }
        BigDecimal amount = req.price().multiply(BigDecimal.valueOf(req.quantity()));
        FeeSettingsService.FeeQuote quote = feeSettings.quote(settings, side, amount, stockMarket);
        return new FeeSettingsService.FeeQuote(
                req.commission() != null ? nz(req.commission()) : quote.commission(),
                req.stampTax() != null ? nz(req.stampTax()) : quote.stampTax(),
                req.otherFee() != null ? nz(req.otherFee()) : quote.transferFee());
    }

    // ==================== 分红 ====================

    @Transactional
    public long createDividend(long userId, DividendRequest req) {
        requireStock(userId, req.stockId());
        checkDate(req.payDate(), "到账日期", true);
        checkDate(blankToNull(req.exDate()), "除权除息日", false);
        return repo.insertDividend(req.stockId(), blankToNull(req.exDate()), req.payDate().trim(),
                req.perShare(), req.quantity(), nz(req.tax()), blankToNull(req.note()), now());
    }

    @Transactional
    public void updateDividend(long userId, long id, DividendRequest req) {
        repo.findDividend(userId, id).orElseThrow(() -> new ApiException(404, "分红记录不存在"));
        requireStock(userId, req.stockId());
        checkDate(req.payDate(), "到账日期", true);
        checkDate(blankToNull(req.exDate()), "除权除息日", false);
        int updated = repo.updateDividend(userId, id, req.stockId(), blankToNull(req.exDate()),
                req.payDate().trim(), req.perShare(), req.quantity(), nz(req.tax()),
                blankToNull(req.note()));
        if (updated == 0) {
            throw new ApiException(404, "分红记录不存在");
        }
    }

    @Transactional
    public void deleteDividend(long userId, long id) {
        repo.findDividend(userId, id).orElseThrow(() -> new ApiException(404, "分红记录不存在"));
        repo.deleteDividend(userId, id);
    }

    // ==================== 导入导出 ====================

    public ImportPayload exportPayload(long userId) {
        List<ImportPayload.StockRow> stocks = repo.findAllStocks(userId).stream()
                .map(s -> new ImportPayload.StockRow(s.id(), s.code(), s.name(), s.market(),
                        s.currency(), s.currentPrice(), s.priceDate(), s.note(), splitTags(s.tags()),
                        blankToNull(s.group()), s.dps(),
                        s.stopProfitPrice(), s.stopLossPrice(),
                        s.stopProfitRatio(), s.stopLossRatio()))
                .toList();
        List<ImportPayload.TradeRow> trades = repo.findAllTrades(userId).stream()
                .map(t -> new ImportPayload.TradeRow(t.stockId(), t.tradeDate(), t.side(), t.price(),
                        t.quantity(), t.commission(), t.stampTax(), t.otherFee(), t.note()))
                .toList();
        List<ImportPayload.DividendRow> dividends = repo.findAllDividends(userId).stream()
                .map(d -> new ImportPayload.DividendRow(d.stockId(), d.exDate(), d.payDate(),
                        d.perShare(), d.quantity(), d.tax(), d.note()))
                .toList();
        return new ImportPayload(stocks, trades, dividends);
    }

    @Transactional
    public ImportResult importPayload(long userId, ImportPayload payload) {
        Map<Long, Long> idMap = new HashMap<>();
        int importedStocks = 0;
        int importedTrades = 0;
        int importedDividends = 0;
        int skipped = 0;

        for (ImportPayload.StockRow row : safe(payload.stocks())) {
            if (row.code() == null || row.code().isBlank()
                    || row.name() == null || row.name().isBlank()) {
                skipped++;
                continue;
            }
            String market = blankToDefault(row.market(), "A股");
            String currency = blankToDefault(row.currency(), "CNY");
            try {
                StopTarget profitTarget = normalizeStopTarget(row.stopProfitPrice(), row.stopProfitRatio(), "止盈");
                StopTarget lossTarget = normalizeStopTarget(row.stopLossPrice(), row.stopLossRatio(), "止损");
                Optional<Stock> existing = repo.findStockByCodeAndMarket(userId, row.code().trim(), market);
                if (existing.isPresent()) {
                    if (row.id() != null) {
                        idMap.put(row.id(), existing.get().id());
                    }
                } else {
                    long newId = repo.insertStock(userId, row.code().trim(), row.name().trim(), market,
                            currency, row.currentPrice(), blankToNull(row.priceDate()),
                            blankToNull(row.note()), joinTags(row.tags()),
                            normalizeGroup(row.group()), normalizeDps(row.dps()), now(),
                            profitTarget.fixedPrice(), lossTarget.fixedPrice(),
                            profitTarget.ratio(), lossTarget.ratio());
                    if (row.id() != null) {
                        idMap.put(row.id(), newId);
                    }
                }
                importedStocks++;
            } catch (RuntimeException ex) {
                skipped++;
            }
        }

        for (ImportPayload.TradeRow row : safe(payload.trades())) {
            Long stockId = resolveStockId(userId, row.stockId(), idMap);
            if (stockId == null || row.price() == null || row.quantity() == null
                    || row.quantity() <= 0 || row.tradeDate() == null) {
                skipped++;
                continue;
            }
            try {
                repo.insertTrade(stockId, row.tradeDate().trim(), normalizeSide(row.side()),
                        row.price(), row.quantity(), nz(row.commission()), nz(row.stampTax()),
                        nz(row.otherFee()), blankToNull(row.note()), now());
                importedTrades++;
            } catch (RuntimeException ex) {
                skipped++;
            }
        }

        for (ImportPayload.DividendRow row : safe(payload.dividends())) {
            Long stockId = resolveStockId(userId, row.stockId(), idMap);
            if (stockId == null || row.perShare() == null || row.quantity() == null
                    || row.quantity() <= 0 || row.payDate() == null) {
                skipped++;
                continue;
            }
            try {
                repo.insertDividend(stockId, blankToNull(row.exDate()), row.payDate().trim(),
                        row.perShare(), row.quantity(), nz(row.tax()), blankToNull(row.note()), now());
                importedDividends++;
            } catch (RuntimeException ex) {
                skipped++;
            }
        }

        return new ImportResult(importedStocks, importedTrades, importedDividends, skipped);
    }

    private Long resolveStockId(long userId, Long requestedId, Map<Long, Long> idMap) {
        if (requestedId == null) {
            return null;
        }
        Long mapped = idMap.get(requestedId);
        if (mapped != null) {
            return mapped;
        }
        return repo.findStock(userId, requestedId).map(Stock::id).orElse(null);
    }

    private static <T> List<T> safe(List<T> list) {
        return list == null ? List.of() : list;
    }

    /** 标签落库：去空白、去重（忽略大小写）、丢非法字符，最多 8 个，空列表存 null。 */
    static String joinTags(List<String> tags) {
        if (tags == null || tags.isEmpty()) {
            return null;
        }
        List<String> cleaned = new ArrayList<>();
        for (String raw : tags) {
            String tag = normalizeTag(raw);
            if (tag == null) {
                continue;
            }
            boolean duplicated = cleaned.stream().anyMatch(existing -> existing.equalsIgnoreCase(tag));
            if (!duplicated) {
                cleaned.add(tag);
            }
            if (cleaned.size() >= MAX_TAGS) {
                break;
            }
        }
        return cleaned.isEmpty() ? null : String.join(TAG_SEPARATOR, cleaned);
    }

    static List<String> splitTags(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (String part : raw.split(TAG_SEPARATOR)) {
            String tag = normalizeTag(part);
            if (tag != null && result.stream().noneMatch(existing -> existing.equalsIgnoreCase(tag))) {
                result.add(tag);
            }
        }
        return List.copyOf(result);
    }

    /** 分组名去空白、限长 16，空串视为未分组 */
    private static String normalizeGroup(String raw) {
        String group = blankToNull(raw);
        if (group == null) {
            return null;
        }
        group = group.replaceAll("[,\\s]+", " ").trim();
        if (group.isEmpty()) {
            return null;
        }
        return group.length() > 16 ? group.substring(0, 16) : group;
    }

    private static BigDecimal normalizeDps(BigDecimal raw) {
        if (raw == null) {
            return null;
        }
        if (raw.signum() < 0) {
            throw new ApiException(400, "每股分红不能为负");
        }
        return raw.stripTrailingZeros().scale() < 0 ? raw.setScale(0) : raw;
    }

    /** 止盈 / 止损价：负数拒绝，0 视为未设置（清除） */
    private static BigDecimal normalizeStopPrice(BigDecimal raw) {
        if (raw == null) {
            return null;
        }
        if (raw.signum() < 0) {
            throw new ApiException(400, "止盈止损价不能为负");
        }
        if (raw.signum() == 0) {
            return null;
        }
        return normalizePrice(raw);
    }

    /** 止盈 / 止损比例（按分红摊薄每股成本的倍数）：负数拒绝，0 视为未设置（清除） */
    private static BigDecimal normalizeStopRatio(BigDecimal raw, String label) {
        if (raw == null) {
            return null;
        }
        if (raw.signum() < 0) {
            throw new ApiException(400, label + "不能为负");
        }
        if (raw.signum() == 0) {
            return null;
        }
        return normalizePrice(raw);
    }

    /** 读取已落库的比例（库中只存归一后的正值，这里仍防御性处理 0 / 负数） */
    private static BigDecimal storedStopRatio(BigDecimal raw) {
        if (raw == null || raw.signum() <= 0) {
            return null;
        }
        return normalizePrice(raw);
    }

    /**
     * 单侧止盈 / 止损的存储形态：固定金额与成本比例二选一。
     * 传了比例（非空非 0）时以比例为准并清空固定价；否则用固定价；两者都空 / 0 表示清除该侧。
     */
    private record StopTarget(BigDecimal fixedPrice, BigDecimal ratio) {
    }

    private static StopTarget normalizeStopTarget(BigDecimal rawPrice, BigDecimal rawRatio, String label) {
        BigDecimal ratio = normalizeStopRatio(rawRatio, label + "比例");
        if (ratio != null) {
            return new StopTarget(null, ratio);
        }
        BigDecimal price = normalizeStopPrice(rawPrice);
        return new StopTarget(price, null);
    }

    /**
     * 单侧生效目标价：比例模式 = 分红摊薄每股成本 × 比例（4 位小数，与行情价同口径）；缺成本时为空。
     * 固定模式直接取固定价（负数 / 0 视为未设置）。
     */
    private static BigDecimal resolveStopTarget(BigDecimal storedRatio, BigDecimal dilutedDividendCost,
                                               BigDecimal storedPrice) {
        if (storedRatio != null) {
            if (dilutedDividendCost == null) {
                return null;
            }
            return normalizePrice(dilutedDividendCost.multiply(storedRatio));
        }
        return normalizeStopPrice(storedPrice);
    }

    private static String normalizeTag(String raw) {
        if (raw == null) {
            return null;
        }
        // 逗号是分隔符，不能留在标签里；换行、制表等空白统一压成单个空格
        String tag = raw.replace(',', ' ').replace('，', ' ').replaceAll("\\s+", " ").trim();
        if (tag.isEmpty()) {
            return null;
        }
        if (tag.length() > MAX_TAG_LENGTH) {
            tag = tag.substring(0, MAX_TAG_LENGTH).trim();
        }
        return tag.isEmpty() ? null : tag;
    }

    // ==================== 工具方法 ====================

    private void validatePosition(long userId, long stockId) {
        long qty = 0;
        for (Trade trade : repo.findTradesByStock(userId, stockId)) {
            qty += SIDE_BUY.equals(trade.side()) ? trade.quantity() : -trade.quantity();
            if (qty < 0) {
                throw new ApiException("卖出数量超过持仓，请先补充更早的买入记录");
            }
        }
    }

    private Stock requireStock(long userId, long id) {
        return repo.findStock(userId, id).orElseThrow(() -> new ApiException(404, "股票不存在"));
    }

    private static String normalizeSide(String side) {
        if (side == null) {
            throw new ApiException("交易方向不能为空");
        }
        String value = side.trim().toLowerCase();
        if ("buy".equals(value) || "买入".equals(side.trim())) {
            return SIDE_BUY;
        }
        if ("sell".equals(value) || "卖出".equals(side.trim())) {
            return SIDE_SELL;
        }
        throw new ApiException("交易方向只能为 buy 或 sell");
    }

    private static void checkDate(String value, String label, boolean required) {
        if (value == null || value.isBlank()) {
            if (required) {
                throw new ApiException(label + "不能为空");
            }
            return;
        }
        try {
            LocalDate.parse(value.trim());
        } catch (DateTimeParseException ex) {
            throw new ApiException(label + "格式应为 YYYY-MM-DD");
        }
    }

    private static BigDecimal nz(BigDecimal value) {
        return value == null ? ZERO : value;
    }

    private static BigDecimal money(BigDecimal value) {
        return value == null ? null : value.setScale(2, RoundingMode.HALF_UP);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String blankToDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private static String today() {
        return LocalDate.now().toString();
    }

    private static String now() {
        return LocalDateTime.now().format(DATE_TIME);
    }
}
