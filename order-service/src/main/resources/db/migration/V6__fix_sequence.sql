-- FIX level idempotency: one row per processed inbound message.
CREATE TABLE processed_fix_messages (
    session_id      TEXT NOT NULL,
    msg_seq_num     BIGINT NOT NULL,
    client_order_id TEXT NOT NULL,
    processed_at    TIMESTAMPTZ NOT NULL,
    PRIMARY KEY (session_id, msg_seq_num)
);
