package com.orderdesk.core.risk;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * Check 2: projected net position = current position + signed working quantity
 * + this order. Long and short limits share the same absolute cap.
 */
public final class PositionLimitCheck implements RiskCheck {

    @Override
    public Optional<RiskReject> check(RiskContext context) {
        RiskLimit limit = context.limit();
        if (limit == null || limit.maxPositionQty() == null || limit.maxPositionQty().signum() <= 0) {
            return Optional.empty();
        }
        BigDecimal projected = context.positionQty().add(context.workingQty()).add(context.signedOrderQty());
        if (projected.abs().compareTo(limit.maxPositionQty()) > 0) {
            return Optional.of(RiskReject.of(RiskRejectReason.POSITION_LIMIT,
                    "projected " + projected + " exceeds +/-" + limit.maxPositionQty()
                            + " (position " + context.positionQty() + ", working " + context.workingQty() + ")"));
        }
        return Optional.empty();
    }

    @Override
    public String name() {
        return "position-limit";
    }
}
