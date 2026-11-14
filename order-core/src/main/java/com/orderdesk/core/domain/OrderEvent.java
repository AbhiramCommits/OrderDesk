package com.orderdesk.core.domain;

import java.math.BigDecimal;

/**
 * Input to the order-state machine. Fill events carry quantity/price; replace
 * acknowledgements carry the new quantity/price. Factories keep call sites
 * explicit about which fields are meaningful.
 */
public record OrderEvent(
        Type type,
        BigDecimal lastQty,
        BigDecimal lastPx,
        String reason,
        BigDecimal newQty,
        BigDecimal newLimitPrice,
        String venue) {

    public enum Type {
        SUBMIT,
        ACK,
        REJECT,
        PARTIAL_FILL,
        FILL,
        CANCEL_REQUEST,
        CANCEL_ACK,
        CANCEL_REJECT,
        REPLACE_REQUEST,
        REPLACE_ACK,
        REPLACE_REJECT,
        EXPIRE
    }

    public static OrderEvent submit() {
        return new OrderEvent(Type.SUBMIT, null, null, null, null, null, null);
    }

    public static OrderEvent ack(String venue) {
        return new OrderEvent(Type.ACK, null, null, null, null, null, venue);
    }

    public static OrderEvent reject(String reason, String venue) {
        return new OrderEvent(Type.REJECT, null, null, reason, null, null, venue);
    }

    public static OrderEvent partialFill(BigDecimal qty, BigDecimal px, String venue) {
        return new OrderEvent(Type.PARTIAL_FILL, qty, px, null, null, null, venue);
    }

    public static OrderEvent fill(BigDecimal qty, BigDecimal px, String venue) {
        return new OrderEvent(Type.FILL, qty, px, null, null, null, venue);
    }

    public static OrderEvent cancelRequest() {
        return new OrderEvent(Type.CANCEL_REQUEST, null, null, null, null, null, null);
    }

    public static OrderEvent cancelAck(String venue) {
        return new OrderEvent(Type.CANCEL_ACK, null, null, null, null, null, venue);
    }

    public static OrderEvent cancelReject(String reason, String venue) {
        return new OrderEvent(Type.CANCEL_REJECT, null, null, reason, null, null, venue);
    }

    public static OrderEvent replaceRequest(BigDecimal qty, BigDecimal px) {
        return new OrderEvent(Type.REPLACE_REQUEST, null, null, null, qty, px, null);
    }

    public static OrderEvent replaceAck(BigDecimal qty, BigDecimal px, String venue) {
        return new OrderEvent(Type.REPLACE_ACK, null, null, null, qty, px, venue);
    }

    public static OrderEvent replaceReject(String reason, String venue) {
        return new OrderEvent(Type.REPLACE_REJECT, null, null, reason, null, null, venue);
    }

    public static OrderEvent expire(String reason) {
        return new OrderEvent(Type.EXPIRE, null, null, reason, null, null, null);
    }
}
