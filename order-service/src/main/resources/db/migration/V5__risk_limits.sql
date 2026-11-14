-- Pre-trade risk limits. A NULL symbol means the limit applies at account level.
CREATE TABLE risk_limits (
    id                 BIGSERIAL PRIMARY KEY,
    account            TEXT NOT NULL,
    symbol             TEXT,
    max_order_notional NUMERIC(20, 2) NOT NULL DEFAULT 1000000,
    max_position_qty   NUMERIC(20, 4) NOT NULL DEFAULT 100000,
    max_order_qty      NUMERIC(20, 4) NOT NULL DEFAULT 100000,
    fat_finger_bps     NUMERIC(10, 2) NOT NULL DEFAULT 500,
    enabled            BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE UNIQUE INDEX uq_risk_limits_account_symbol ON risk_limits (account, COALESCE(symbol, '*'));
