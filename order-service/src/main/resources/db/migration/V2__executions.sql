-- Execution reports received from venues (and local acknowledgements).
CREATE TABLE executions (
    id            UUID PRIMARY KEY,
    order_id      UUID NOT NULL REFERENCES orders (id) ON DELETE CASCADE,
    venue         TEXT,
    exec_id       TEXT NOT NULL UNIQUE,
    exec_type     TEXT NOT NULL,
    last_qty      NUMERIC(20, 4) NOT NULL DEFAULT 0,
    last_px       NUMERIC(20, 6) NOT NULL DEFAULT 0,
    transact_time TIMESTAMPTZ NOT NULL,
    raw_fix       TEXT
);

CREATE INDEX idx_executions_order_id ON executions (order_id);
