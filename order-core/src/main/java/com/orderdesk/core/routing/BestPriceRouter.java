package com.orderdesk.core.routing;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.orderdesk.core.domain.Order;
import com.orderdesk.core.domain.Side;

/**
 * Price-first routing: sweeps venues from best price to worst, filling each
 * venue's advertised capacity up to the requested quantity.
 */
public final class BestPriceRouter implements SmartOrderRouter {

    @Override
    public String name() {
        return "BEST_PRICE";
    }

    @Override
    public List<ChildOrderSlice> route(Order order, BigDecimal quantity, BigDecimal limitPrice,
                                       List<VenueSnapshot> venues, int maxChildOrders) {
        Comparator<VenueSnapshot> best = order.side() == Side.BUY
                ? Comparator.comparing(VenueSnapshot::price).thenComparingLong(VenueSnapshot::latencyMicros)
                : Comparator.comparing(VenueSnapshot::price).reversed()
                        .thenComparingLong(VenueSnapshot::latencyMicros);
        List<VenueSnapshot> eligible = venues.stream()
                .filter(v -> v.remainingCapacity().signum() > 0)
                .filter(v -> crosses(order.side(), v.price(), limitPrice))
                .sorted(best)
                .toList();

        List<ChildOrderSlice> slices = new ArrayList<>();
        BigDecimal remaining = quantity;
        int max = Math.max(1, maxChildOrders);
        for (VenueSnapshot venue : eligible) {
            if (remaining.signum() <= 0 || slices.size() >= max) {
                break;
            }
            BigDecimal allocation = remaining.min(venue.remainingCapacity());
            if (allocation.signum() > 0) {
                slices.add(new ChildOrderSlice(venue.venueId(), allocation, venue.price()));
                remaining = remaining.subtract(allocation);
            }
        }
        return slices;
    }

    static boolean crosses(Side side, BigDecimal price, BigDecimal limitPrice) {
        if (limitPrice == null || price == null) {
            return true;
        }
        return side == Side.BUY ? price.compareTo(limitPrice) <= 0 : price.compareTo(limitPrice) >= 0;
    }
}
