package com.orderdesk.core.risk;

import java.math.BigDecimal;
import java.util.Optional;

/** Check 1: per-account/symbol order quantity and notional caps, plus enabled flag. */
public final class OrderSizeCheck implements RiskCheck {

    @Override
    public Optional<RiskReject> check(RiskContext context) {
        RiskLimit limit = context.limit();
        if (limit == null) {
            return Optional.empty();
        }
        if (!limit.enabled()) {
            return Optional.of(RiskReject.of(RiskRejectReason.TRADING_DISABLED,
                    "limits disabled for " + limit.account() + "/" + (limit.symbol() == null ? "*" : limit.symbol())));
        }
        BigDecimal qty = context.request().qty();
        if (limit.maxOrderQty() != null && qty.compareTo(limit.maxOrderQty()) > 0) {
            return Optional.of(RiskReject.of(RiskRejectReason.MAX_ORDER_QTY,
                    "qty " + qty + " > max " + limit.maxOrderQty()));
        }
        BigDecimal px = context.request().limitPrice() != null ? context.request().limitPrice()
                : context.referencePrice();
        if (limit.maxOrderNotional() != null && px != null) {
            BigDecimal notional = qty.multiply(px);
            if (notional.compareTo(limit.maxOrderNotional()) > 0) {
                return Optional.of(RiskReject.of(RiskRejectReason.MAX_ORDER_NOTIONAL,
                        "notional " + notional.setScale(2, java.math.RoundingMode.HALF_UP)
                                + " > max " + limit.maxOrderNotional()));
            }
        }
        return Optional.empty();
    }

    @Override
    public String name() {
        return "order-size";
    }
}
