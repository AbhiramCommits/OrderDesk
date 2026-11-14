package com.orderdesk.core.risk;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Optional;

import com.orderdesk.core.domain.Side;

/**
 * Check 4: duplicate/self-cross protection within a configurable window.
 * A duplicate is the same account/symbol/side/qty/price submitted recently;
 * a self-cross is an opposite working order whose limit crosses this one.
 */
public final class DuplicateOrderCheck implements RiskCheck {

    @Override
    public Optional<RiskReject> check(RiskContext context) {
        Duration window = context.duplicateWindow();
        BigDecimal price = context.request().limitPrice();
        for (RiskContext.RecentOrder recent : context.recentOrders()) {
            if (recent.clientOrderId().equals(context.request().clientOrderId())) {
                continue;
            }
            if (Duration.between(recent.createdAt(), context.now()).compareTo(window) > 0) {
                continue;
            }
            if (recent.side() == context.request().side()
                    && recent.qty().compareTo(context.request().qty()) == 0
                    && equal(recent.limitPrice(), price)) {
                return Optional.of(RiskReject.of(RiskRejectReason.DUPLICATE_ORDER,
                        "same account/symbol/side/qty/price as " + recent.clientOrderId()));
            }
            if (!recent.state().isTerminal() && crosses(recent, context.request().side(), price)) {
                return Optional.of(RiskReject.of(RiskRejectReason.SELF_CROSS,
                        "would cross working order " + recent.clientOrderId() + " at " + recent.limitPrice()));
            }
        }
        return Optional.empty();
    }

    private static boolean crosses(RiskContext.RecentOrder recent, Side newSide, BigDecimal newPrice) {
        if (recent.side() == newSide || recent.limitPrice() == null || newPrice == null) {
            return false;
        }
        return newSide == Side.BUY ? newPrice.compareTo(recent.limitPrice()) >= 0
                : newPrice.compareTo(recent.limitPrice()) <= 0;
    }

    private static boolean equal(BigDecimal a, BigDecimal b) {
        if (a == null || b == null) {
            return a == b;
        }
        return a.compareTo(b) == 0;
    }

    @Override
    public String name() {
        return "duplicate-self-cross";
    }
}
