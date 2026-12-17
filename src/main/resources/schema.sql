CREATE TABLE IF NOT EXISTS stocks (
    id            INTEGER PRIMARY KEY AUTOINCREMENT,
    code          TEXT    NOT NULL,
    name          TEXT    NOT NULL,
    market        TEXT    NOT NULL DEFAULT 'A股',
    currency      TEXT    NOT NULL DEFAULT 'CNY',
    current_price REAL,
    price_date    TEXT,
    note          TEXT,
    created_at    TEXT    NOT NULL,
    UNIQUE (code, market)
);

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
