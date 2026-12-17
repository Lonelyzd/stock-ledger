package com.lonelyzd.stockledger.dto;

/**
 * 股票联想结果。仅用于新建股票时的自动补全，不落库。
 *
 * @param code     证券代码（A 股 6 位，港股 5 位，美股字母）
 * @param name     证券名称
 * @param market   归一化市场，取值与前端 markets 选项一致：A股 / 港股 / 美股 / 基金 / 可转债 / 其他
 * @param currency 币种：CNY / HKD / USD
 * @param exchange 原始交易所描述，如 沪A、深A、NASDAQ，仅用于展示
 * @param pinyin   拼音首字母，便于按拼音搜索时展示
 */
public record StockSuggestion(
        String code,
        String name,
        String market,
        String currency,
        String exchange,
        String pinyin) {
}
