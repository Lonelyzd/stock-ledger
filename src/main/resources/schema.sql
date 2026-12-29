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
    -- 止盈价 / 止损价（原币种），可空；只做持仓列表触发提示，不影响盈亏核算
    stop_profit_price REAL,
    stop_loss_price   REAL,
    -- 止盈 / 止损比例（按分红摊薄每股成本的倍数，如 1.025 / 0.975），可空；
    -- 每侧与固定金额二选一，非空时目标价 = 分红摊薄每股成本 × 比例
    stop_profit_ratio REAL,
    stop_loss_ratio   REAL,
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
-- annual_dividend_target 为年度收息目标（人民币，可空），用于持有页展示目标达成进度。
CREATE TABLE IF NOT EXISTS user_prefs (
    user_id               INTEGER PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    cost_basis            TEXT    NOT NULL DEFAULT 'average',
    annual_dividend_target REAL,
    updated_at            TEXT    NOT NULL
);

-- 心选（自选列表）：放进心选的股票，只跟踪现价与备注，不产生持仓 / 流水，可一键转为持仓。
-- 完善版（对标股息罐罐）：支持分组、目标买卖价 / 目标股息率双模式、股息率网格单股覆盖；
-- 目标变更历史见 wishlist_target_history，全局股息率网格模板见 wishlist_yield_grid。
-- 同一用户下（code + market）唯一；user_id 关联账户，删除用户时级联清理。
CREATE TABLE IF NOT EXISTS wishlist (
    id                INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id           INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    code              TEXT    NOT NULL,
    name              TEXT    NOT NULL,
    market            TEXT    NOT NULL DEFAULT 'A股',
    currency          TEXT    NOT NULL DEFAULT 'CNY',
    current_price     REAL,
    price_date        TEXT,
    note              TEXT,
    -- 心选分组（单选，如「高息蓝筹」），空表示未分组
    grp               TEXT,
    -- 预估每股年度分红（原币种），用于按目标股息率换算目标价与股息率网格
    dps               REAL,
    -- 目标模式：price=按目标价，yield=按目标股息率
    target_mode       TEXT    NOT NULL DEFAULT 'price',
    target_buy_price  REAL,
    target_sell_price REAL,
    target_buy_yield  REAL,
    target_sell_yield REAL,
    -- 单股专属股息率网格档位（JSON 数组），为空表示沿用全局模板
    yield_grid        TEXT,
    -- 建仓规划（JSON：{totalAmount, note, updatedAt, batches:[{price, amount, quantity, status, ...}]}），
    -- 为空表示未规划；不建独立表，随心选条目级联清理
    build_plan        TEXT,
    created_at        TEXT    NOT NULL,
    UNIQUE (user_id, code, market)
);

CREATE INDEX IF NOT EXISTS idx_wishlist_user ON wishlist(user_id);

-- 心选目标变化留痕：每次新增 / 编辑导致目标参数变化时自动追加一条，可回查。
CREATE TABLE IF NOT EXISTS wishlist_target_history (
    id                INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id           INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    wishlist_id       INTEGER NOT NULL REFERENCES wishlist(id) ON DELETE CASCADE,
    mode              TEXT    NOT NULL DEFAULT 'price',
    target_buy_price  REAL,
    target_sell_price REAL,
    target_buy_yield  REAL,
    target_sell_yield REAL,
    dps               REAL,
    note              TEXT,
    changed_at        TEXT    NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_wishlist_history_user ON wishlist_target_history(user_id, wishlist_id, id);

-- 全局股息率网格模板：每用户一套，tiers 为 JSON 数组 [{yield, action, label}]。
CREATE TABLE IF NOT EXISTS wishlist_yield_grid (
    user_id    INTEGER PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    tiers      TEXT    NOT NULL,
    updated_at TEXT    NOT NULL
);

-- 备忘录：记录某只股票在什么价位买入 / 卖出，可设有效期（expire_date 为空表示长期有效），
-- 状态 pending=待办 / done=已完成 / canceled=已取消（done_at 记录完成时间，非完成态为空）。
-- 每条独立成行（同一只股票可有多条）；不参与导入导出，user_id 关联账户，删除用户时级联清理。
CREATE TABLE IF NOT EXISTS memo (
    id          INTEGER PRIMARY KEY AUTOINCREMENT,
    user_id     INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    code        TEXT    NOT NULL,
    name        TEXT    NOT NULL,
    market      TEXT    NOT NULL DEFAULT 'A股',
    side        TEXT    NOT NULL CHECK (side IN ('buy', 'sell')),
    price       REAL    NOT NULL CHECK (price > 0),
    quantity    INTEGER CHECK (quantity IS NULL OR quantity > 0),
    expire_date TEXT,
    status      TEXT    NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'done', 'canceled')),
    note        TEXT,
    created_at  TEXT    NOT NULL,
    updated_at  TEXT    NOT NULL,
    done_at     TEXT
);

CREATE INDEX IF NOT EXISTS idx_memo_user ON memo(user_id, status, expire_date);
