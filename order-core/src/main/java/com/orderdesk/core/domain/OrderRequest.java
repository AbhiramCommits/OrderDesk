package com.orderdesk.core.domain;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Objects;

/**
 * A new-order request as received from FIX or the REST blotter.
 * Validation happens here so both entry paths share the same rules.
 */
public record OrderRequest(
        String clientOrderId,
        String account,
        String symbol,
        Side side,
        OrderType orderType,
        TimeInForce timeInForce,
        BigDecimal qty,
        BigDecimal limitPrice) {

    public OrderRequest {
        clientOrderId = requireText(clientOrderId, "clientOrderId");
        account = requireText(account, "account");
        symbol = requireText(symbol, "symbol").toUpperCase(Locale.ROOT);
        Objects.requireNonNull(side, "side");
        Objects.requireNonNull(orderType, "orderType");
        Objects.requireNonNull(timeInForce, "timeInForce");
        Objects.requireNonNull(qty, "qty");
        if (qty.signum() <= 0) {
            throw new IllegalArgumentException("qty must be positive");
        }
        if (orderType == OrderType.LIMIT) {
            if (limitPrice == null || limitPrice.signum() <= 0) {
                throw new IllegalArgumentException("limitPrice must be positive for LIMIT orders");
            }
        } else {
            limitPrice = null;
        }
    }

    private static String requireText(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value.trim();
    }
}
