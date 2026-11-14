package com.orderdesk.core.routing;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import com.orderdesk.core.domain.Order;

/**
 * Splits a parent order into venue child slices. Implementations must respect
 * the limit price and per-venue capacity, and must never return slices whose
 * total exceeds the requested quantity.
 */
public interface SmartOrderRouter {

    String name();

    List<ChildOrderSlice> route(Order order, BigDecimal quantity, BigDecimal limitPrice,
                                List<VenueSnapshot> venues, int maxChildOrders);

    /**
     * Re-route an unfilled remainder after a venue reject/timeout. Excluded
     * venues are filtered out; the remainder may itself be split again.
     */
    default List<ChildOrderSlice> reroute(Order order, BigDecimal quantity, BigDecimal limitPrice,
                                          List<VenueSnapshot> venues, Set<String> excludedVenues,
                                          int maxChildOrders) {
        List<VenueSnapshot> eligible = venues.stream()
                .filter(v -> excludedVenues == null || !excludedVenues.contains(v.venueId()))
                .toList();
        return route(order, quantity, limitPrice, eligible, maxChildOrders);
    }
}
