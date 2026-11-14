package com.orderdesk.core.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable snapshot of an order. All state changes return a new instance; the
 * service layer persists the snapshot and uses {@code version} for optimistic
 * concurrency control.
 */
public record Order(
        UUID id,
        String clientOrderId,
        String origClientOrderId,
        String account,
        String symbol,
        Side side,
        OrderType orderType,
        TimeInForce timeInForce,
        BigDecimal qty,
        BigDecimal limitPrice,
        BigDecimal leavesQty,
        BigDecimal cumQty,
        BigDecimal avgPx,
        OrderState state,
        String rejectReason,
        String venue,
        Instant createdAt,
        Instant updatedAt,
        long version) {

    public Order {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(clientOrderId, "clientOrderId");
        Objects.requireNonNull(account, "account");
        Objects.requireNonNull(symbol, "symbol");
        Objects.requireNonNull(side, "side");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(qty, "qty");
        Objects.requireNonNull(leavesQty, "leavesQty");
        Objects.requireNonNull(cumQty, "cumQty");
        Objects.requireNonNull(avgPx, "avgPx");
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(updatedAt, "updatedAt");
    }

    public static Order newOrder(OrderRequest request, Instant now) {
        return new Order(
                UUID.randomUUID(),
                request.clientOrderId(),
                null,
                request.account(),
                request.symbol(),
                request.side(),
                request.orderType(),
                request.timeInForce(),
                request.qty(),
                request.limitPrice(),
                request.qty(),
                BigDecimal.ZERO.setScale(4),
                BigDecimal.ZERO.setScale(6),
                OrderState.NEW,
                null,
                null,
                now,
                now,
                0L);
    }

    public Order withState(OrderState newState, String reason, Instant at) {
        return new Order(id, clientOrderId, origClientOrderId, account, symbol, side, orderType, timeInForce,
                qty, limitPrice, leavesQty, cumQty, avgPx, newState, reason, venue, createdAt, at, version);
    }

    public Order withFill(BigDecimal newCumQty, BigDecimal newLeavesQty, BigDecimal newAvgPx, OrderState newState,
                          String fillVenue, Instant at) {
        return new Order(id, clientOrderId, origClientOrderId, account, symbol, side, orderType, timeInForce,
                qty, limitPrice, newLeavesQty, newCumQty, newAvgPx, newState, rejectReason,
                fillVenue == null ? venue : fillVenue, createdAt, at, version);
    }

    public Order withReplace(BigDecimal newQty, BigDecimal newLimitPrice, BigDecimal newLeavesQty,
                             OrderState newState, String atVenue, Instant at) {
        return new Order(id, clientOrderId, origClientOrderId, account, symbol, side, orderType, timeInForce,
                newQty, newLimitPrice, newLeavesQty, cumQty, avgPx, newState, rejectReason,
                atVenue == null ? venue : atVenue, createdAt, at, version);
    }

    public Order withOrigClientOrderId(String orig) {
        return new Order(id, clientOrderId, orig, account, symbol, side, orderType, timeInForce,
                qty, limitPrice, leavesQty, cumQty, avgPx, state, rejectReason, venue, createdAt, updatedAt, version);
    }

    public Order withVersion(long newVersion) {
        return new Order(id, clientOrderId, origClientOrderId, account, symbol, side, orderType, timeInForce,
                qty, limitPrice, leavesQty, cumQty, avgPx, state, rejectReason, venue, createdAt, updatedAt,
                newVersion);
    }

    public BigDecimal notional() {
        BigDecimal px = limitPrice == null ? avgPx : limitPrice;
        return qty.multiply(px == null ? BigDecimal.ZERO : px);
    }
}
