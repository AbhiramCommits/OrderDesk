package com.orderdesk.service.order;

import java.time.Instant;
import java.util.UUID;

import com.orderdesk.core.domain.Order;

/** Spring application event consumed by the SSE broadcaster. */
public record OrderChangedEvent(String type, Order order, Instant at) {

    public static OrderChangedEvent order(Order order) {
        return new OrderChangedEvent("ORDER", order, Instant.now());
    }

    public static OrderChangedEvent execution(Order order) {
        return new OrderChangedEvent("EXECUTION", order, Instant.now());
    }

    public static OrderChangedEvent riskReject(UUID orderId, String reason) {
        return new OrderChangedEvent("RISK_REJECT", null, Instant.now());
    }
}
