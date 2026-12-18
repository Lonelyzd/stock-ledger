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
    -- 持仓分组（单选，如「养老仓」），空表示未分组
    grp           TEXT,
    -- 预估每股年度分红（原币种），为空时由近 12 个月实收分红推算
    dps           REAL,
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

-- 每用户、每市场的费用参数：ETF（基金）与股票的费率彼此独立。
-- 费率列统一以「百分比」存储：0.025 = 万分之 2.5。
-- 同一用户的同一市场只有一条记录，UNIQUE (user_id, market) 同时作为 UPSERT 的冲突目标。
-- 没有记录时服务端按市场回落默认值，不单独插入初始化行。
CREATE TABLE IF NOT EXISTS user_settings (
    user_id              INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    market               TEXT    NOT NULL DEFAULT 'A股',
    buy_commission_rate  REAL    NOT NULL DEFAULT 0.025,
    sell_commission_rate REAL    NOT NULL DEFAULT 0.025,
    stamp_tax_rate       REAL    NOT NULL DEFAULT 0.05,
    transfer_fee_rate    REAL    NOT NULL DEFAULT 0.001,
    min_commission       REAL    NOT NULL DEFAULT 5,
    auto_fee             INTEGER NOT NULL DEFAULT 1,
    updated_at           TEXT    NOT NULL,
    UNIQUE (user_id, market)
);

-- 分红覆盖目标：用户把每月固定生活支出设成目标，年化分红能覆盖多少就算「点亮」。
CREATE TABLE IF NOT EXISTS dividend_goals (
    id             INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id        INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    name           TEXT    NOT NULL,
    monthly_amount REAL    NOT NULL CHECK (monthly_amount > 0),
    sort_order     INTEGER NOT NULL DEFAULT 0,
    created_at     TEXT    NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_goals_user ON dividend_goals(user_id, sort_order, id);

-- 用户级偏好：成本口径（average 加权平均 / diluted 摊薄 / dilutedDividend 分红摊薄），一个用户一行。
CREATE TABLE IF NOT EXISTS user_prefs (
    user_id    INTEGER PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    cost_basis TEXT    NOT NULL DEFAULT 'average',
    updated_at TEXT    NOT NULL
);
