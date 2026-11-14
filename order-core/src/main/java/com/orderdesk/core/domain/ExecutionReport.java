package com.orderdesk.core.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * An execution report. {@code venue} is null for gateway-level reports and set
 * for reports that originate from a routed child order.
 */
public record ExecutionReport(
        String execId,
        UUID orderId,
        String venue,
        ExecType execType,
        BigDecimal lastQty,
        BigDecimal lastPx,
        Instant transactTime,
        String rawFix,
        String text) {

    public ExecutionReport {
        if (execId == null || execId.isBlank()) {
            throw new IllegalArgumentException("execId is required");
        }
        if (execType == null) {
            throw new IllegalArgumentException("execType is required");
        }
        if (lastQty == null) {
            lastQty = BigDecimal.ZERO;
        }
        if (lastPx == null) {
            lastPx = BigDecimal.ZERO;
        }
        if (transactTime == null) {
            transactTime = Instant.now();
        }
    }

    public static ExecutionReport ack(UUID orderId, String venue, String execId) {
        return new ExecutionReport(execId, orderId, venue, ExecType.NEW, BigDecimal.ZERO, BigDecimal.ZERO,
                Instant.now(), null, "Accepted");
    }

    public static ExecutionReport fill(UUID orderId, String venue, String execId, BigDecimal qty, BigDecimal px,
                                       boolean complete) {
        return new ExecutionReport(execId, orderId, venue, complete ? ExecType.FILL : ExecType.PARTIAL_FILL,
                qty, px, Instant.now(), null, complete ? "Filled" : "Partially filled");
    }

    public static ExecutionReport reject(UUID orderId, String venue, String execId, String reason) {
        return new ExecutionReport(execId, orderId, venue, ExecType.REJECTED, BigDecimal.ZERO, BigDecimal.ZERO,
                Instant.now(), null, reason);
    }
}
