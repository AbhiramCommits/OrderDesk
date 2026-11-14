package com.orderdesk.service.persistence;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.postgresql.util.PGobject;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class AuditRepository {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public AuditRepository(JdbcTemplate jdbc, ObjectMapper objectMapper) {
        this.jdbc = jdbc;
        this.objectMapper = objectMapper;
    }

    public void append(UUID orderId, String actor, String action, String fromState, String toState,
                       Map<String, Object> detail) {
        PGobject json = new PGobject();
        json.setType("jsonb");
        try {
            json.setValue(objectMapper.writeValueAsString(detail == null ? Map.of() : detail));
        } catch (Exception e) {
            throw new IllegalStateException("cannot serialize audit detail", e);
        }
        jdbc.update("""
                INSERT INTO order_audit (order_id, at, actor, action, from_state, to_state, detail)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, orderId, java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC), actor, action,
                fromState, toState, json);
    }

    public List<AuditEntry> findByOrderId(UUID orderId) {
        return jdbc.query("""
                SELECT id, order_id, at, actor, action, from_state, to_state, detail
                  FROM order_audit WHERE order_id = ? ORDER BY at, id
                """, (rs, rowNum) -> new AuditEntry(
                rs.getLong("id"),
                rs.getObject("order_id", UUID.class),
                rs.getObject("at", java.time.OffsetDateTime.class).toInstant(),
                rs.getString("actor"),
                rs.getString("action"),
                rs.getString("from_state"),
                rs.getString("to_state"),
                parseDetail(rs.getString("detail"))), orderId);
    }

    public long count() {
        Long count = jdbc.queryForObject("SELECT count(*) FROM order_audit", Long.class);
        return count == null ? 0L : count;
    }

    private Map<String, Object> parseDetail(String raw) {
        if (raw == null || raw.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(raw, MAP_TYPE);
        } catch (JsonProcessingException e) {
            return Map.of("raw", raw);
        }
    }

    public record AuditEntry(long id, UUID orderId, Instant at, String actor, String action,
                             String fromState, String toState, Map<String, Object> detail) {
    }
}
