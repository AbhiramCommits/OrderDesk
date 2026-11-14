-- Orders: the aggregate root of the persisted order-state machine.
CREATE TABLE orders (
    id                   UUID PRIMARY KEY,
    client_order_id      TEXT NOT NULL UNIQUE,
    orig_client_order_id TEXT,
    account              TEXT NOT NULL,
    symbol               TEXT NOT NULL,
    side                 TEXT NOT NULL,
    order_type           TEXT NOT NULL,
    time_in_force        TEXT NOT NULL,
    qty                  NUMERIC(20, 4) NOT NULL,
    limit_price          NUMERIC(20, 6),
    leaves_qty           NUMERIC(20, 4) NOT NULL,
    cum_qty              NUMERIC(20, 4) NOT NULL DEFAULT 0,
    avg_px               NUMERIC(20, 6) NOT NULL DEFAULT 0,
    state                TEXT NOT NULL,
    reject_reason        TEXT,
    venue                TEXT,
    created_at           TIMESTAMPTZ NOT NULL,
    updated_at           TIMESTAMPTZ NOT NULL,
    version              BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX idx_orders_account_symbol ON orders (account, symbol);
CREATE INDEX idx_orders_state ON orders (state);
CREATE INDEX idx_orders_created_at ON orders (created_at);
