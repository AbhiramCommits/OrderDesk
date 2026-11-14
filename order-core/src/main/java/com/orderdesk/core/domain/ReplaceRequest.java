package com.orderdesk.core.domain;

import java.math.BigDecimal;

/** A cancel/replace request, from FIX OrderCancelReplaceRequest(35=G) or the blotter. */
public record ReplaceRequest(
        String origClientOrderId,
        String newClientOrderId,
        BigDecimal qty,
        BigDecimal limitPrice) {

    public ReplaceRequest {
        if (origClientOrderId == null || origClientOrderId.isBlank()) {
            throw new IllegalArgumentException("origClientOrderId is required");
        }
        if (qty != null && qty.signum() <= 0) {
            throw new IllegalArgumentException("qty must be positive when supplied");
        }
        if (limitPrice != null && limitPrice.signum() <= 0) {
            throw new IllegalArgumentException("limitPrice must be positive when supplied");
        }
    }
}
