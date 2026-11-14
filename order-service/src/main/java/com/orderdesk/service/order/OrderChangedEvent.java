package com.orderdesk.service.order;

import java.time.Instant;

import com.orderdesk.core.domain.ExecType;
import com.orderdesk.core.domain.Order;

/** Spring application event consumed by the SSE broadcaster and FIX notifier. */
public record OrderChangedEvent(String type, Order order, ExecType execType, Instant at) {

    public static OrderChangedEvent order(Order order) {
        return new OrderChangedEvent("ORDER", order, null, Instant.now());
    }

    public static OrderChangedEvent execution(Order order, ExecType execType) {
        return new OrderChangedEvent("EXECUTION", order, execType, Instant.now());
    }

    public static OrderChangedEvent riskReject(Order order, String reason) {
        return new OrderChangedEvent("RISK_REJECT", order, ExecType.REJECTED, Instant.now());
    }
}
