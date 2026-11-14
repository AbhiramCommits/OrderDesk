package com.orderdesk.service.persistence;

import java.sql.ResultSet;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import com.orderdesk.core.domain.ExecType;
import com.orderdesk.core.domain.ExecutionReport;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class ExecutionRepository {

    private final JdbcTemplate jdbc;

    public ExecutionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** @return true when this exec id was new, false when it was a replay */
    public boolean insert(ExecutionReport report) {
        int inserted = jdbc.update("""
                INSERT INTO executions (id, order_id, venue, exec_id, exec_type, last_qty, last_px,
                                        transact_time, raw_fix)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (exec_id) DO NOTHING
                """,
                UUID.randomUUID(), report.orderId(), report.venue(), report.execId(), report.execType().name(),
                report.lastQty(), report.lastPx(), ts(report.transactTime()), report.rawFix());
        return inserted == 1;
    }

    public boolean existsByExecId(String execId) {
        Boolean exists = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM executions WHERE exec_id = ?)",
                Boolean.class, execId);
        return Boolean.TRUE.equals(exists);
    }

    public List<ExecutionReport> findByOrderId(UUID orderId) {
        return jdbc.query("""
                SELECT exec_id, order_id, venue, exec_type, last_qty, last_px, transact_time, raw_fix
                  FROM executions WHERE order_id = ? ORDER BY transact_time, exec_id
                """, mapper, orderId);
    }

    public List<ExecutionReport> findRecent(int limit) {
        return jdbc.query("""
                SELECT exec_id, order_id, venue, exec_type, last_qty, last_px, transact_time, raw_fix
                  FROM executions ORDER BY transact_time DESC LIMIT ?
                """, mapper, limit);
    }

    public long count() {
        Long count = jdbc.queryForObject("SELECT count(*) FROM executions", Long.class);
        return count == null ? 0L : count;
    }

    public long countByVenue(String venue) {
        Long count = jdbc.queryForObject("SELECT count(*) FROM executions WHERE venue = ? AND exec_type IN "
                + "('PARTIAL_FILL','FILL')", Long.class, venue);
        return count == null ? 0L : count;
    }

    private static OffsetDateTime ts(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static final RowMapper<ExecutionReport> mapper = (ResultSet rs, int rowNum) -> new ExecutionReport(
            rs.getString("exec_id"),
            rs.getObject("order_id", UUID.class),
            rs.getString("venue"),
            ExecType.valueOf(rs.getString("exec_type")),
            rs.getBigDecimal("last_qty"),
            rs.getBigDecimal("last_px"),
            rs.getObject("transact_time", OffsetDateTime.class).toInstant(),
            rs.getString("raw_fix"),
            null);
}
