package com.orderdesk.core.statemachine;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Map;

import com.orderdesk.core.domain.Order;
import com.orderdesk.core.domain.OrderEvent;
import com.orderdesk.core.domain.OrderState;
import com.orderdesk.core.domain.TransitionResult;

/**
 * Deterministic, persisted order-state machine.
 *
 * <p>Illegal transitions never mutate the order: they return a rejected
 * {@link TransitionResult} with a human readable reason so the caller can send
 * an OrderCancelReject / business reject instead of silently dropping traffic.
 * Fill arithmetic (cum, leaves, volume-weighted average price) is recomputed
 * from the order snapshot on every fill, which makes replay idempotent once an
 * execution id has been de-duplicated.</p>
 */
public final class OrderStateMachine {

    private static final BigDecimal ZERO_QTY = new BigDecimal("0.0000");
    private static final BigDecimal ZERO_PX = new BigDecimal("0.000000");
    private static final int QTY_SCALE = 4;
    private static final int PX_SCALE = 6;

    private record Key(OrderState from, OrderEvent.Type event) {
    }

    private static final Map<Key, OrderState> SIMPLE_TRANSITIONS = Map.ofEntries(
            Map.entry(new Key(OrderState.NEW, OrderEvent.Type.SUBMIT), OrderState.PENDING_NEW),
            Map.entry(new Key(OrderState.NEW, OrderEvent.Type.REJECT), OrderState.REJECTED),
            Map.entry(new Key(OrderState.PENDING_NEW, OrderEvent.Type.ACK), OrderState.WORKING),
            Map.entry(new Key(OrderState.PENDING_NEW, OrderEvent.Type.REJECT), OrderState.REJECTED),
            Map.entry(new Key(OrderState.WORKING, OrderEvent.Type.CANCEL_REQUEST), OrderState.PENDING_CANCEL),
            Map.entry(new Key(OrderState.PARTIALLY_FILLED, OrderEvent.Type.CANCEL_REQUEST), OrderState.PENDING_CANCEL),
            Map.entry(new Key(OrderState.PENDING_CANCEL, OrderEvent.Type.CANCEL_ACK), OrderState.CANCELED),
            Map.entry(new Key(OrderState.WORKING, OrderEvent.Type.REPLACE_REQUEST), OrderState.PENDING_REPLACE),
            Map.entry(new Key(OrderState.PARTIALLY_FILLED, OrderEvent.Type.REPLACE_REQUEST), OrderState.PENDING_REPLACE),
            Map.entry(new Key(OrderState.WORKING, OrderEvent.Type.EXPIRE), OrderState.EXPIRED),
            Map.entry(new Key(OrderState.PARTIALLY_FILLED, OrderEvent.Type.EXPIRE), OrderState.EXPIRED),
            Map.entry(new Key(OrderState.PENDING_NEW, OrderEvent.Type.EXPIRE), OrderState.EXPIRED));

    public TransitionResult apply(Order current, OrderEvent event) {
        if (event == null || event.type() == null) {
            return TransitionResult.rejected(current, "missing order event");
        }
        if (current.state().isTerminal()) {
            return TransitionResult.rejected(current,
                    "illegal transition " + current.state() + " + " + event.type()
                            + ": order " + current.clientOrderId() + " is terminal");
        }

        return switch (event.type()) {
            case PARTIAL_FILL, FILL -> applyFill(current, event);
            case CANCEL_REJECT -> applyCancelReject(current, event);
            case REPLACE_ACK -> applyReplaceAck(current, event);
            case REPLACE_REJECT -> applyReplaceReject(current, event);
            default -> applySimple(current, event);
        };
    }

    private TransitionResult applySimple(Order current, OrderEvent event) {
        OrderState target = SIMPLE_TRANSITIONS.get(new Key(current.state(), event.type()));
        if (target == null) {
            return illegal(current, event);
        }
        Instant now = Instant.now();
        String reason = null;
        BigDecimal leaves = current.leavesQty();
        if (event.type() == OrderEvent.Type.CANCEL_ACK || event.type() == OrderEvent.Type.EXPIRE) {
            leaves = ZERO_QTY;
        }
        String venue = event.venue() == null ? current.venue() : event.venue();
        if (event.type() == OrderEvent.Type.REJECT) {
            reason = event.reason() == null ? "rejected" : event.reason();
        }
        Order next = new Order(current.id(), current.clientOrderId(), current.origClientOrderId(),
                current.account(), current.symbol(), current.side(), current.orderType(), current.timeInForce(),
                current.qty(), current.limitPrice(), leaves, current.cumQty(), current.avgPx(), target,
                reason, venue, current.createdAt(), now, current.version());
        return TransitionResult.accepted(next);
    }

    private TransitionResult applyFill(Order current, OrderEvent event) {
        if (current.state() != OrderState.WORKING && current.state() != OrderState.PARTIALLY_FILLED
                && current.state() != OrderState.PENDING_CANCEL && current.state() != OrderState.PENDING_REPLACE) {
            return illegal(current, event);
        }
        BigDecimal lastQty = event.lastQty();
        BigDecimal lastPx = event.lastPx();
        if (lastQty == null || lastQty.signum() <= 0) {
            return TransitionResult.rejected(current, "fill quantity must be positive");
        }
        if (lastPx == null || lastPx.signum() <= 0) {
            return TransitionResult.rejected(current, "fill price must be positive");
        }
        if (lastQty.compareTo(current.leavesQty()) > 0) {
            return TransitionResult.rejected(current,
                    "overfill: fill qty " + lastQty + " exceeds leaves " + current.leavesQty());
        }
        FillMath math = computeFill(current.cumQty(), current.avgPx(), lastQty, lastPx);
        BigDecimal newCum = math.cumQty();
        BigDecimal newLeaves = current.leavesQty().subtract(lastQty).setScale(QTY_SCALE, RoundingMode.HALF_UP);
        if (newLeaves.signum() < 0) {
            newLeaves = ZERO_QTY;
        }
        OrderState target = newLeaves.signum() == 0 ? OrderState.FILLED : OrderState.PARTIALLY_FILLED;
        Order next = current.withFill(newCum, newLeaves, math.avgPx(), target, event.venue(), Instant.now());
        return TransitionResult.accepted(next);
    }

    private TransitionResult applyCancelReject(Order current, OrderEvent event) {
        if (current.state() != OrderState.PENDING_CANCEL) {
            return illegal(current, event);
        }
        OrderState target = current.cumQty().signum() > 0 ? OrderState.PARTIALLY_FILLED : OrderState.WORKING;
        Order next = new Order(current.id(), current.clientOrderId(), current.origClientOrderId(),
                current.account(), current.symbol(), current.side(), current.orderType(), current.timeInForce(),
                current.qty(), current.limitPrice(), current.leavesQty(), current.cumQty(), current.avgPx(),
                target, event.reason(), current.venue(), current.createdAt(), Instant.now(), current.version());
        return TransitionResult.accepted(next);
    }

    private TransitionResult applyReplaceAck(Order current, OrderEvent event) {
        if (current.state() != OrderState.PENDING_REPLACE) {
            return illegal(current, event);
        }
        BigDecimal newQty = event.newQty() == null ? current.qty() : event.newQty();
        BigDecimal newPx = event.newLimitPrice() == null ? current.limitPrice() : event.newLimitPrice();
        if (newQty.compareTo(current.cumQty()) <= 0) {
            return TransitionResult.rejected(current, "replace qty must exceed cumulative filled qty");
        }
        BigDecimal leaves = newQty.subtract(current.cumQty()).setScale(QTY_SCALE, RoundingMode.HALF_UP);
        OrderState target = current.cumQty().signum() > 0 ? OrderState.PARTIALLY_FILLED : OrderState.WORKING;
        Order next = current.withReplace(newQty, newPx, leaves, target, event.venue(), Instant.now());
        return TransitionResult.accepted(next);
    }

    private TransitionResult applyReplaceReject(Order current, OrderEvent event) {
        if (current.state() != OrderState.PENDING_REPLACE) {
            return illegal(current, event);
        }
        OrderState target = current.cumQty().signum() > 0 ? OrderState.PARTIALLY_FILLED : OrderState.WORKING;
        Order next = new Order(current.id(), current.clientOrderId(), current.origClientOrderId(),
                current.account(), current.symbol(), current.side(), current.orderType(), current.timeInForce(),
                current.qty(), current.limitPrice(), current.leavesQty(), current.cumQty(), current.avgPx(),
                target, event.reason(), current.venue(), current.createdAt(), Instant.now(), current.version());
        return TransitionResult.accepted(next);
    }

    private TransitionResult illegal(Order current, OrderEvent event) {
        return TransitionResult.rejected(current,
                "illegal transition " + current.state() + " + " + event.type());
    }

    /** Result of applying a fill to cumulative state. */
    public record FillMath(BigDecimal cumQty, BigDecimal avgPx) {
    }

    /**
     * Volume-weighted average price across the order's life:
     * avg' = (avg * cum + px * qty) / (cum + qty).
     */
    public static FillMath computeFill(BigDecimal priorCum, BigDecimal priorAvg, BigDecimal lastQty,
                                       BigDecimal lastPx) {
        BigDecimal newCum = priorCum.add(lastQty).setScale(QTY_SCALE, RoundingMode.HALF_UP);
        BigDecimal priorNotional = priorAvg.multiply(priorCum);
        BigDecimal newNotional = priorNotional.add(lastPx.multiply(lastQty));
        BigDecimal avg = newCum.signum() == 0
                ? ZERO_PX
                : newNotional.divide(newCum, PX_SCALE, RoundingMode.HALF_UP);
        return new FillMath(newCum, avg);
    }
}
