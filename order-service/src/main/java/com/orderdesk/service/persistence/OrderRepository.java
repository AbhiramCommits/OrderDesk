package com.orderdesk.service.persistence;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.orderdesk.core.domain.Order;
import com.orderdesk.core.domain.OrderState;
import com.orderdesk.core.domain.OrderType;
import com.orderdesk.core.domain.Side;
import com.orderdesk.core.domain.TimeInForce;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

/**
 * Plain-Spring-JDBC repository for orders. All writes are guarded by the
 * optimistic {@code version} column.
 */
@Repository
public class OrderRepository {

    private static final String COLUMNS = """
            id, client_order_id, orig_client_order_id, account, symbol, side, order_type,
            time_in_force, qty, limit_price, leaves_qty, cum_qty, avg_px, state, reject_reason,
            venue, created_at, updated_at, version
            """;

    private final JdbcTemplate jdbc;

    public OrderRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(Order order) {
        if (!insertIfAbsent(order)) {
            throw new org.springframework.dao.DuplicateKeyException(
                    "order " + order.clientOrderId() + " already exists");
        }
    }

    /** @return true when inserted, false when the client order id already exists */
    public boolean insertIfAbsent(Order order) {
        int inserted = jdbc.update("""
                INSERT INTO orders (id, client_order_id, orig_client_order_id, account, symbol, side, order_type,
                                    time_in_force, qty, limit_price, leaves_qty, cum_qty, avg_px, state,
                                    reject_reason, venue, created_at, updated_at, version)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (client_order_id) DO NOTHING
                """,
                order.id(), order.clientOrderId(), order.origClientOrderId(), order.account(), order.symbol(),
                order.side().name(), order.orderType().name(), order.timeInForce().name(), order.qty(),
                order.limitPrice(), order.leavesQty(), order.cumQty(), order.avgPx(), order.state().name(),
                order.rejectReason(), order.venue(), ts(order.createdAt()), ts(order.updatedAt()),
                order.version());
        return inserted == 1;
    }

    /**
     * Compare-and-set update on the version column.
     *
     * @return 1 when the row was updated, 0 when another writer won the race
     */
    public int update(Order next, long expectedVersion) {
        return jdbc.update("""
                UPDATE orders
                   SET orig_client_order_id = ?, account = ?, symbol = ?, side = ?, order_type = ?,
                       time_in_force = ?, qty = ?, limit_price = ?, leaves_qty = ?, cum_qty = ?, avg_px = ?,
                       state = ?, reject_reason = ?, venue = ?, updated_at = ?, version = version + 1
                 WHERE id = ? AND version = ?
                """,
                next.origClientOrderId(), next.account(), next.symbol(), next.side().name(),
                next.orderType().name(), next.timeInForce().name(), next.qty(), next.limitPrice(),
                next.leavesQty(), next.cumQty(), next.avgPx(), next.state().name(), next.rejectReason(),
                next.venue(), ts(next.updatedAt()), next.id(), expectedVersion);
    }

    public Optional<Order> findById(UUID id) {
        return jdbc.query("SELECT " + COLUMNS + " FROM orders WHERE id = ?", mapper, id).stream().findFirst();
    }

    public Optional<Order> findByIdForUpdate(UUID id) {
        return jdbc.query("SELECT " + COLUMNS + " FROM orders WHERE id = ? FOR UPDATE", mapper, id)
                .stream().findFirst();
    }

    public Optional<Order> findByClientOrderId(String clientOrderId) {
        return jdbc.query("SELECT " + COLUMNS + " FROM orders WHERE client_order_id = ?", mapper, clientOrderId)
                .stream().findFirst();
    }

    public List<Order> find(String account, String symbol, OrderState state, Instant since, int limit) {
        StringBuilder sql = new StringBuilder("SELECT ").append(COLUMNS).append(" FROM orders WHERE 1 = 1");
        java.util.ArrayList<Object> args = new java.util.ArrayList<>();
        if (account != null && !account.isBlank()) {
            sql.append(" AND account = ?");
            args.add(account);
        }
        if (symbol != null && !symbol.isBlank()) {
            sql.append(" AND symbol = ?");
            args.add(symbol.toUpperCase());
        }
        if (state != null) {
            sql.append(" AND state = ?");
            args.add(state.name());
        }
        if (since != null) {
            sql.append(" AND updated_at >= ?");
            args.add(ts(since));
        }
        sql.append(" ORDER BY created_at DESC LIMIT ?");
        args.add(Math.max(1, Math.min(limit, 2000)));
        return jdbc.query(sql.toString(), mapper, args.toArray());
    }

    public BigDecimal workingSignedQty(String account, String symbol, String excludedClientOrderId) {
        BigDecimal value = jdbc.queryForObject("""
                SELECT COALESCE(SUM(CASE WHEN side = 'BUY' THEN leaves_qty ELSE -leaves_qty END), 0)
                  FROM orders
                 WHERE account = ? AND symbol = ?
                   AND state IN ('PENDING_NEW', 'WORKING', 'PENDING_CANCEL', 'PENDING_REPLACE', 'PARTIALLY_FILLED')
                   AND client_order_id <> ?
                """, BigDecimal.class, account, symbol, excludedClientOrderId == null ? "" : excludedClientOrderId);
        return value == null ? BigDecimal.ZERO : value;
    }

    /** Recent identical orders (duplicate protection), already filtered in SQL. */
    public List<Order> findDuplicates(String account, String symbol, Side side, BigDecimal qty,
                                      BigDecimal limitPrice, Instant since, String excludedClientOrderId) {
        String sql = "SELECT " + COLUMNS + " FROM orders"
                + " WHERE account = ? AND symbol = ? AND side = ? AND qty = ?"
                + " AND limit_price IS NOT DISTINCT FROM ? AND created_at >= ? AND client_order_id <> ?"
                + " ORDER BY created_at DESC LIMIT 20";
        return jdbc.query(sql, mapper, account, symbol, side.name(), qty, limitPrice,
                ts(since), excludedClientOrderId == null ? "" : excludedClientOrderId);
    }

    /** Recent working orders on the opposite side whose limit could cross this one. */
    public List<Order> findCrossing(String account, String symbol, Side side, BigDecimal limitPrice,
                                    Instant since, String excludedClientOrderId) {
        if (limitPrice == null) {
            return List.of();
        }
        String comparison = side == Side.BUY ? "limit_price <= ?" : "limit_price >= ?";
        String sql = "SELECT " + COLUMNS + " FROM orders"
                + " WHERE account = ? AND symbol = ? AND side = ?"
                + " AND state IN ('WORKING', 'PARTIALLY_FILLED')"
                + " AND limit_price IS NOT NULL AND " + comparison
                + " AND created_at >= ? AND client_order_id <> ?"
                + " ORDER BY created_at DESC LIMIT 20";
        return jdbc.query(sql, mapper, account, symbol,
                (side == Side.BUY ? Side.SELL : Side.BUY).name(), limitPrice, ts(since),
                excludedClientOrderId == null ? "" : excludedClientOrderId);
    }

    public List<Order> findRecent(String account, String symbol, Instant since) {
        return jdbc.query("SELECT " + COLUMNS + " FROM orders WHERE account = ? AND symbol = ?"
                + " AND created_at >= ? ORDER BY created_at DESC LIMIT 200",
                mapper, account, symbol, ts(since));
    }

    public List<Order> listNonTerminal() {
        return jdbc.query("SELECT " + COLUMNS
                + " FROM orders WHERE state NOT IN ('FILLED', 'CANCELED', 'REJECTED', 'EXPIRED')"
                + " ORDER BY created_at", mapper);
    }

    public long countByState(OrderState state) {
        Long count = jdbc.queryForObject("SELECT count(*) FROM orders WHERE state = ?", Long.class, state.name());
        return count == null ? 0L : count;
    }

    public long countNonTerminal() {
        Long count = jdbc.queryForObject(
                "SELECT count(*) FROM orders WHERE state NOT IN ('FILLED','CANCELED','REJECTED','EXPIRED')",
                Long.class);
        return count == null ? 0L : count;
    }

    private static OffsetDateTime ts(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static final RowMapper<Order> mapper = (ResultSet rs, int rowNum) -> new Order(
            rs.getObject("id", UUID.class),
            rs.getString("client_order_id"),
            rs.getString("orig_client_order_id"),
            rs.getString("account"),
            rs.getString("symbol"),
            Side.valueOf(rs.getString("side")),
            OrderType.valueOf(rs.getString("order_type")),
            TimeInForce.valueOf(rs.getString("time_in_force")),
            scale(rs.getBigDecimal("qty"), 4),
            rs.getBigDecimal("limit_price"),
            scale(rs.getBigDecimal("leaves_qty"), 4),
            scale(rs.getBigDecimal("cum_qty"), 4),
            scale(rs.getBigDecimal("avg_px"), 6),
            OrderState.valueOf(rs.getString("state")),
            rs.getString("reject_reason"),
            rs.getString("venue"),
            rs.getObject("created_at", OffsetDateTime.class).toInstant(),
            rs.getObject("updated_at", OffsetDateTime.class).toInstant(),
            rs.getLong("version"));

    private static BigDecimal scale(BigDecimal value, int scale) {
        return value == null ? BigDecimal.ZERO.setScale(scale) : value.setScale(scale, java.math.RoundingMode.HALF_UP);
    }
}
