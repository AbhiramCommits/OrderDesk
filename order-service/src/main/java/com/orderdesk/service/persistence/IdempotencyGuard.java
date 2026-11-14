package com.orderdesk.service.persistence;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Durable FIX-level idempotency. The primary key (session_id, msg_seq_num)
 * makes a replayed inbound message a single atomic INSERT ... ON CONFLICT.
 */
@Repository
public class IdempotencyGuard {

    private final JdbcTemplate jdbc;

    public IdempotencyGuard(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** @return true when this (session, sequence) pair has not been processed before */
    public boolean markProcessed(String sessionId, long msgSeqNum, String clientOrderId) {
        if (sessionId == null || msgSeqNum <= 0) {
            return true;
        }
        int inserted = jdbc.update("""
                INSERT INTO processed_fix_messages (session_id, msg_seq_num, client_order_id, processed_at)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (session_id, msg_seq_num) DO NOTHING
                """, sessionId, msgSeqNum, clientOrderId,
                java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC));
        return inserted == 1;
    }
}
