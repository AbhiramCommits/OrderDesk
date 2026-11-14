package com.orderdesk.service.persistence;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Durable FIX-level idempotency. The primary key (session_id, msg_seq_num)
 * makes a replayed inbound message a single atomic INSERT ... ON CONFLICT.
 *
 * <p>A client that reconnects with a reset sequence may legitimately reuse a
 * sequence number with a different ClOrdID. That is not a replay of the same
 * message, so the row is repointed at the new order and processing continues;
 * only an exact (session, sequence, client_order_id) replay is a no-op.</p>
 */
@Repository
public class IdempotencyGuard {

    private final JdbcTemplate jdbc;

    public IdempotencyGuard(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** @return true when this exact message has not been processed before */
    public boolean markProcessed(String sessionId, long msgSeqNum, String clientOrderId) {
        if (sessionId == null || msgSeqNum <= 0) {
            return true;
        }
        int inserted = jdbc.update("""
                INSERT INTO processed_fix_messages (session_id, msg_seq_num, client_order_id, processed_at)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (session_id, msg_seq_num) DO NOTHING
                """, sessionId, msgSeqNum, clientOrderId, now());
        if (inserted == 1) {
            return true;
        }
        List<String> existing = jdbc.queryForList(
                "SELECT client_order_id FROM processed_fix_messages WHERE session_id = ? AND msg_seq_num = ?",
                String.class, sessionId, msgSeqNum);
        if (!existing.isEmpty() && clientOrderId.equals(existing.get(0))) {
            return false;
        }
        // Sequence reuse after a client reconnect: treat as a fresh message.
        jdbc.update("""
                UPDATE processed_fix_messages
                   SET client_order_id = ?, processed_at = ?
                 WHERE session_id = ? AND msg_seq_num = ?
                """, clientOrderId, now(), sessionId, msgSeqNum);
        return true;
    }

    private static OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }
}
