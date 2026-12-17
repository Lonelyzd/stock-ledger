-- 用户表：用户名大小写不敏感唯一（COLLATE NOCASE，仅对 ASCII 生效，注册时限制为字母数字下划线）
CREATE TABLE IF NOT EXISTS users (
    id            INTEGER PRIMARY KEY AUTOINCREMENT,
    username      TEXT    NOT NULL COLLATE NOCASE UNIQUE,
    password_hash TEXT    NOT NULL,
    created_at    TEXT    NOT NULL
);

-- 股票表：user_id 为空表示「尚未归属任何账户」的遗留数据，第一个注册的账户会认领
CREATE TABLE IF NOT EXISTS stocks (
    id            INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id       INTEGER REFERENCES users(id) ON DELETE CASCADE,
    code          TEXT    NOT NULL,
    name          TEXT    NOT NULL,
    market        TEXT    NOT NULL DEFAULT 'A股',
    currency      TEXT    NOT NULL DEFAULT 'CNY',
    current_price REAL,
    price_date    TEXT,
    note          TEXT,
    tags          TEXT,
    created_at    TEXT    NOT NULL,
    UNIQUE (user_id, code, market)
);

-- 注意：stocks(user_id) 的索引由 SchemaMigration 创建。旧版本 db 里 stocks 还没有 user_id 列，
-- 若在这里建索引会导致启动直接失败（no such column: user_id）。

CREATE TABLE IF NOT EXISTS trades (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    stock_id    INTEGER NOT NULL REFERENCES stocks(id) ON DELETE CASCADE,
    trade_date  TEXT    NOT NULL,
    side        TEXT    NOT NULL CHECK (side IN ('buy', 'sell')),
    price       REAL    NOT NULL CHECK (price > 0),
    quantity    INTEGER NOT NULL CHECK (quantity > 0),
    commission  REAL    NOT NULL DEFAULT 0,
    stamp_tax   REAL    NOT NULL DEFAULT 0,
    other_fee   REAL    NOT NULL DEFAULT 0,
    note        TEXT,
    created_at  TEXT    NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_trades_stock ON trades(stock_id, trade_date, id);

CREATE TABLE IF NOT EXISTS dividends (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    stock_id    INTEGER NOT NULL REFERENCES stocks(id) ON DELETE CASCADE,
    ex_date     TEXT,
    pay_date    TEXT    NOT NULL,
    per_share   REAL    NOT NULL CHECK (per_share > 0),
    quantity    INTEGER NOT NULL CHECK (quantity > 0),
    tax         REAL    NOT NULL DEFAULT 0,
    note        TEXT,
    created_at  TEXT    NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_dividends_stock ON dividends(stock_id, pay_date, id);
