-- Immutable audit trail: one row per order state transition.
CREATE TABLE order_audit (
    id         BIGSERIAL PRIMARY KEY,
    order_id   UUID NOT NULL,
    at         TIMESTAMPTZ NOT NULL,
    actor      TEXT NOT NULL,
    action     TEXT NOT NULL,
    from_state TEXT,
    to_state   TEXT,
    detail     JSONB
);

CREATE INDEX idx_order_audit_order_at ON order_audit (order_id, at);
