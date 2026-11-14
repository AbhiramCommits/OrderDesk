package com.orderdesk.service.order;

import java.math.BigDecimal;

import com.orderdesk.core.domain.Order;

/**
 * Boundary to the venue layer. The FIX implementation routes child orders to
 * exchange-sim initiator sessions; the embedded implementation drives the
 * simulator in-process for integration tests.
 */
public interface OrderDispatcher {

    void dispatch(Order order, BigDecimal limitPrice);

    void cancel(Order order);

    void replace(Order order, BigDecimal newQty, BigDecimal newLimitPrice);

    /** Venue status for the health bar; empty when FIX is disabled / embedded. */
    java.util.List<VenueStatus> venueStatus();

    record VenueStatus(String venue, boolean sessionUp, long sent, long rejected) {
    }
}
