package com.orderdesk.service.persistence;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class PositionRepository {

    private final JdbcTemplate jdbc;

    public PositionRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<PositionRow> find(String account, String symbol) {
        return jdbc.query("SELECT account, symbol, net_qty, avg_px, realized_pnl FROM positions"
                + " WHERE account = ? AND symbol = ?", mapper, account, symbol).stream().findFirst();
    }

    public List<PositionRow> findAll() {
        return jdbc.query("SELECT account, symbol, net_qty, avg_px, realized_pnl FROM positions"
                + " ORDER BY account, symbol", mapper);
    }

    public void upsert(String account, String symbol, BigDecimal netQty, BigDecimal avgPx,
                       BigDecimal realizedPnl) {
        jdbc.update("""
                INSERT INTO positions (account, symbol, net_qty, avg_px, realized_pnl)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (account, symbol) DO UPDATE
                   SET net_qty = EXCLUDED.net_qty, avg_px = EXCLUDED.avg_px,
                       realized_pnl = EXCLUDED.realized_pnl
                """, account, symbol, netQty, avgPx, realizedPnl);
    }

    public long count() {
        Long count = jdbc.queryForObject("SELECT count(*) FROM positions", Long.class);
        return count == null ? 0L : count;
    }

    private static final RowMapper<PositionRow> mapper = (ResultSet rs, int rowNum) -> new PositionRow(
            rs.getString("account"),
            rs.getString("symbol"),
            rs.getBigDecimal("net_qty"),
            rs.getBigDecimal("avg_px"),
            rs.getBigDecimal("realized_pnl"));

    public record PositionRow(String account, String symbol, BigDecimal netQty, BigDecimal avgPx,
                              BigDecimal realizedPnl) {
    }
}
