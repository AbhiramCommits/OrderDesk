package com.orderdesk.service.persistence;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class RiskLimitRepository {

    private final JdbcTemplate jdbc;

    public RiskLimitRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** The symbol-specific limit wins over the account-level (NULL symbol) limit. */
    public Optional<RiskLimitRow> find(String account, String symbol) {
        return jdbc.query("""
                SELECT id, account, symbol, max_order_notional, max_position_qty, max_order_qty,
                       fat_finger_bps, enabled
                  FROM risk_limits
                 WHERE account = ? AND (symbol = ? OR symbol IS NULL)
                 ORDER BY symbol NULLS LAST
                 LIMIT 1
                """, mapper, account, symbol).stream().findFirst();
    }

    public List<RiskLimitRow> findAll() {
        return jdbc.query("""
                SELECT id, account, symbol, max_order_notional, max_position_qty, max_order_qty,
                       fat_finger_bps, enabled
                  FROM risk_limits ORDER BY account, symbol NULLS FIRST
                """, mapper);
    }

    public long insert(String account, String symbol, BigDecimal maxOrderNotional, BigDecimal maxPositionQty,
                       BigDecimal maxOrderQty, BigDecimal fatFingerBps, boolean enabled) {
        Long id = jdbc.queryForObject("""
                INSERT INTO risk_limits (account, symbol, max_order_notional, max_position_qty, max_order_qty,
                                         fat_finger_bps, enabled)
                VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id
                """, Long.class, account, symbol, maxOrderNotional, maxPositionQty, maxOrderQty,
                fatFingerBps, enabled);
        return id == null ? 0L : id;
    }

    private static final RowMapper<RiskLimitRow> mapper = (ResultSet rs, int rowNum) -> new RiskLimitRow(
            rs.getLong("id"),
            rs.getString("account"),
            rs.getString("symbol"),
            rs.getBigDecimal("max_order_notional"),
            rs.getBigDecimal("max_position_qty"),
            rs.getBigDecimal("max_order_qty"),
            rs.getBigDecimal("fat_finger_bps"),
            rs.getBoolean("enabled"));

    public record RiskLimitRow(long id, String account, String symbol, BigDecimal maxOrderNotional,
                               BigDecimal maxPositionQty, BigDecimal maxOrderQty, BigDecimal fatFingerBps,
                               boolean enabled) {
    }
}
