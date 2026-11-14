package com.orderdesk.core.domain;

import java.math.BigDecimal;

import static java.util.Objects.requireNonNull;

/** A cancel request, either from FIX OrderCancelRequest(35=F) or the blotter. */
public record CancelRequest(String clientOrderId, String origClientOrderId, String symbol, Side side, BigDecimal qty) {

    public CancelRequest {
        if (origClientOrderId == null || origClientOrderId.isBlank()) {
            throw new IllegalArgumentException("origClientOrderId is required");
        }
        requireNonNull(symbol, "symbol");
        requireNonNull(side, "side");
        if (qty != null && qty.signum() <= 0) {
            throw new IllegalArgumentException("qty must be positive when supplied");
        }
    }
}
