package com.lonelyzd.stockledger.web;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lonelyzd.stockledger.domain.Dividend;
import com.lonelyzd.stockledger.domain.Trade;
import com.lonelyzd.stockledger.dto.ImportPayload;
import com.lonelyzd.stockledger.dto.ImportResult;
import com.lonelyzd.stockledger.dto.PortfolioResponse;
import com.lonelyzd.stockledger.dto.StockMetrics;
import com.lonelyzd.stockledger.service.PortfolioService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class PortfolioController {

    private static final byte[] UTF8_BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

    private final PortfolioService service;
    private final ObjectMapper objectMapper;

    public PortfolioController(PortfolioService service, ObjectMapper objectMapper) {
        this.service = service;
        this.objectMapper = objectMapper;
    }

    @GetMapping("/portfolio")
    public PortfolioResponse portfolio(@RequestAttribute("userId") long userId) {
        return service.buildPortfolio(userId);
    }

    @PostMapping("/import")
    public ImportResult importData(@RequestAttribute("userId") long userId,
                                   @RequestBody ImportPayload payload) {
        return service.importPayload(userId, payload);
    }

    @GetMapping("/export/json")
    public ResponseEntity<byte[]> exportJson(@RequestAttribute("userId") long userId)
            throws JsonProcessingException {
        byte[] bytes = objectMapper.writerWithDefaultPrettyPrinter()
                .writeValueAsBytes(service.exportPayload(userId));
        return download(bytes, "application/json;charset=UTF-8",
                "stock-ledger-" + LocalDate.now() + ".json");
    }

    @GetMapping("/export/trades.csv")
    public ResponseEntity<byte[]> exportTradesCsv(@RequestAttribute("userId") long userId) {
        PortfolioResponse portfolio = service.buildPortfolio(userId);
        Map<Long, StockMetrics> index = indexStocks(portfolio);

        List<String[]> rows = new ArrayList<>();
        rows.add(new String[]{"股票代码", "股票名称", "方向", "成交日期", "成交价", "数量",
                "佣金", "印花税", "其他费用", "备注"});
        for (Trade trade : portfolio.trades()) {
            StockMetrics stock = index.get(trade.stockId());
            rows.add(new String[]{
                    stock == null ? "" : stock.code(),
                    stock == null ? "" : stock.name(),
                    "buy".equals(trade.side()) ? "买入" : "卖出",
                    trade.tradeDate(),
                    plain(trade.price()),
                    String.valueOf(trade.quantity()),
                    plain(trade.commission()),
                    plain(trade.stampTax()),
                    plain(trade.otherFee()),
                    trade.note()});
        }
        return download(csv(rows), "text/csv;charset=UTF-8",
                "trades-" + LocalDate.now() + ".csv");
    }

    @GetMapping("/export/dividends.csv")
    public ResponseEntity<byte[]> exportDividendsCsv(@RequestAttribute("userId") long userId) {
        PortfolioResponse portfolio = service.buildPortfolio(userId);
        Map<Long, StockMetrics> index = indexStocks(portfolio);

        List<String[]> rows = new ArrayList<>();
        rows.add(new String[]{"股票代码", "股票名称", "除权除息日", "到账日期", "每股分红", "股数",
                "扣税", "备注"});
        for (Dividend dividend : portfolio.dividends()) {
            StockMetrics stock = index.get(dividend.stockId());
            rows.add(new String[]{
                    stock == null ? "" : stock.code(),
                    stock == null ? "" : stock.name(),
                    dividend.exDate(),
                    dividend.payDate(),
                    plain(dividend.perShare()),
                    String.valueOf(dividend.quantity()),
                    plain(dividend.tax()),
                    dividend.note()});
        }
        return download(csv(rows), "text/csv;charset=UTF-8",
                "dividends-" + LocalDate.now() + ".csv");
    }

    private static Map<Long, StockMetrics> indexStocks(PortfolioResponse portfolio) {
        Map<Long, StockMetrics> index = new HashMap<>();
        for (StockMetrics stock : portfolio.stocks()) {
            index.put(stock.id(), stock);
        }
        return index;
    }

    private static ResponseEntity<byte[]> download(byte[] body, String contentType, String filename) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, contentType)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .body(body);
    }

    private static byte[] csv(List<String[]> rows) {
        StringBuilder sb = new StringBuilder();
        for (String[] row : rows) {
            for (int i = 0; i < row.length; i++) {
                if (i > 0) {
                    sb.append(',');
                }
                sb.append(cell(row[i]));
            }
            sb.append("\r\n");
        }
        byte[] content = sb.toString().getBytes(StandardCharsets.UTF_8);
        byte[] result = new byte[UTF8_BOM.length + content.length];
        System.arraycopy(UTF8_BOM, 0, result, 0, UTF8_BOM.length);
        System.arraycopy(content, 0, result, UTF8_BOM.length, content.length);
        return result;
    }

    private static String cell(String value) {
        if (value == null) {
            return "";
        }
        if (value.contains(",") || value.contains("\"") || value.contains("\n") || value.contains("\r")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

    private static String plain(BigDecimal value) {
        return value == null ? "" : value.stripTrailingZeros().toPlainString();
    }
}
