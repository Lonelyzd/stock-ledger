package com.lonelyzd.stockledger.domain;

/**
 * 账本账户。密码只以哈希形式存在数据库，本对象不带任何凭据字段。
 */
public record User(long id, String username, String createdAt) {
}
