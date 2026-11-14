package com.orderdesk.core.routing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.orderdesk.core.domain.Order;

/**
 * Splits a parent order in proportion to capacity, latency and recent fill
 * quality: faster venues with low reject rates receive a larger share.
 *
 * <pre>weight = capacity * (1 - rejectRate) * 1_000_000 / latencyMicros</pre>
 */
public final class LatencyWeightedSplitRouter implements SmartOrderRouter {

    private static final BigDecimal MILLION = new BigDecimal("1000000");

    @Override
    public String name() {
        return "LATENCY_WEIGHTED";
    }

    @Override
    public List<ChildOrderSlice> route(Order order, BigDecimal quantity, BigDecimal limitPrice,
                                       List<VenueSnapshot> venues, int maxChildOrders) {
        List<VenueSnapshot> eligible = venues.stream()
                .filter(v -> v.remainingCapacity().signum() > 0 && v.latencyMicros() > 0)
                .filter(v -> BestPriceRouter.crosses(order.side(), v.price(), limitPrice))
                .sorted(Comparator.comparing((VenueSnapshot v) -> weight(v)
                        .divide(v.price().max(BigDecimal.ONE), 10, RoundingMode.HALF_UP)).reversed())
                .limit(Math.max(1, maxChildOrders))
                .toList();
        if (eligible.isEmpty()) {
            return List.of();
        }

        BigDecimal totalWeight = eligible.stream().map(this::weight).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (totalWeight.signum() <= 0) {
            return List.of();
        }

        List<ChildOrderSlice> slices = new ArrayList<>();
        BigDecimal allocated = BigDecimal.ZERO;
        for (VenueSnapshot venue : eligible) {
            BigDecimal share = quantity.multiply(weight(venue))
                    .divide(totalWeight, 4, RoundingMode.DOWN)
                    .min(venue.remainingCapacity());
            if (share.signum() > 0) {
                slices.add(new ChildOrderSlice(venue.venueId(), share, venue.price()));
                allocated = allocated.add(share);
            }
        }

        BigDecimal leftover = quantity.subtract(allocated);
        if (leftover.signum() > 0) {
            for (int i = 0; i < slices.size() && leftover.signum() > 0; i++) {
                ChildOrderSlice slice = slices.get(i);
                BigDecimal venueRoom = eligible.stream()
                        .filter(v -> v.venueId().equals(slice.venueId()))
                        .map(VenueSnapshot::remainingCapacity)
                        .findFirst().orElse(BigDecimal.ZERO)
                        .subtract(slice.qty());
                BigDecimal extra = leftover.min(venueRoom.max(BigDecimal.ZERO));
                if (extra.signum() > 0) {
                    slices.set(i, new ChildOrderSlice(slice.venueId(), slice.qty().add(extra), slice.price()));
                    leftover = leftover.subtract(extra);
                }
            }
        }
        return slices;
    }

    private BigDecimal weight(VenueSnapshot venue) {
        BigDecimal quality = BigDecimal.ONE.subtract(
                venue.rejectRate().min(BigDecimal.ONE).max(BigDecimal.ZERO));
        return venue.remainingCapacity().multiply(quality).multiply(MILLION)
                .divide(BigDecimal.valueOf(venue.latencyMicros()), 8, RoundingMode.HALF_UP);
    }
}
