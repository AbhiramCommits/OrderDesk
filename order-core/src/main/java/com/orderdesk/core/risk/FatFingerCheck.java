package com.orderdesk.core.risk;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;

/**
 * Check 3: fat-finger guard. A limit price more than N basis points away from
 * the reference price is rejected.
 */
public final class FatFingerCheck implements RiskCheck {

    private static final BigDecimal TEN_THOUSAND = new BigDecimal("10000");

    @Override
    public Optional<RiskReject> check(RiskContext context) {
        RiskLimit limit = context.limit();
        if (limit == null || limit.fatFingerBps() == null || limit.fatFingerBps().signum() <= 0) {
            return Optional.empty();
        }
        BigDecimal price = context.request().limitPrice();
        BigDecimal reference = context.referencePrice();
        if (price == null || reference == null || reference.signum() <= 0) {
            return Optional.empty();
        }
        BigDecimal deviationBps = price.subtract(reference).abs()
                .multiply(TEN_THOUSAND)
                .divide(reference, 2, RoundingMode.HALF_UP);
        if (deviationBps.compareTo(limit.fatFingerBps()) > 0) {
            return Optional.of(RiskReject.of(RiskRejectReason.FAT_FINGER,
                    "price " + price + " is " + deviationBps + "bps from reference " + reference
                            + " (limit " + limit.fatFingerBps() + "bps)"));
        }
        return Optional.empty();
    }

    @Override
    public String name() {
        return "fat-finger";
    }
}
