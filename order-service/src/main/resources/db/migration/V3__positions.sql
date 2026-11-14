-- Running positions reconciled from executions.
CREATE TABLE positions (
    account      TEXT NOT NULL,
    symbol       TEXT NOT NULL,
    net_qty      NUMERIC(20, 4) NOT NULL DEFAULT 0,
    avg_px       NUMERIC(20, 6) NOT NULL DEFAULT 0,
    realized_pnl NUMERIC(20, 6) NOT NULL DEFAULT 0,
    PRIMARY KEY (account, symbol)
);
