package com.orderdesk.core.risk;

import java.util.List;
import java.util.Optional;

/**
 * A single, individually testable pre-trade check. Checks run in a fixed order
 * and the first rejection wins.
 */
public interface RiskCheck {

    Optional<RiskReject> check(RiskContext context);

    String name();

    static RiskEngine defaultEngine() {
        return new RiskEngine(List.of(
                new OrderSizeCheck(),
                new PositionLimitCheck(),
                new FatFingerCheck(),
                new DuplicateOrderCheck(),
                new KillSwitchCheck()));
    }
}
