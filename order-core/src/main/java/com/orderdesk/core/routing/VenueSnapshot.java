package com.orderdesk.core.routing;

import java.math.BigDecimal;

/** A venue's current quote, latency, recent reject rate and remaining capacity. */
public record VenueSnapshot(
        String venueId,
        BigDecimal price,
        long latencyMicros,
        BigDecimal rejectRate,
        BigDecimal remainingCapacity) {

    public VenueSnapshot {
        price = price == null ? BigDecimal.ZERO : price;
        rejectRate = rejectRate == null ? BigDecimal.ZERO : rejectRate;
        remainingCapacity = remainingCapacity == null ? BigDecimal.ZERO : remainingCapacity;
    }
}
