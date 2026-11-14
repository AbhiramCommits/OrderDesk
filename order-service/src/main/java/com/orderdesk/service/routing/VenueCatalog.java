package com.orderdesk.service.routing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

import com.orderdesk.core.routing.VenueSnapshot;
import com.orderdesk.service.config.OrderDeskProperties;
import org.springframework.stereotype.Component;

/** Builds routing snapshots from the configured venue catalogue. */
@Component
public class VenueCatalog {

    private final OrderDeskProperties properties;

    public VenueCatalog(OrderDeskProperties properties) {
        this.properties = properties;
    }

    public List<VenueSnapshot> snapshots() {
        return properties.getFix().getVenues().stream()
                .map(v -> new VenueSnapshot(v.getId(), quote(v), v.getLatencyMicros(), v.getRejectRate(),
                        v.getCapacity()))
                .toList();
    }

    public BigDecimal quote(OrderDeskProperties.Venue venue) {
        BigDecimal multiplier = BigDecimal.ONE.add(
                venue.getPriceOffsetBps().divide(new BigDecimal("10000"), 8, RoundingMode.HALF_UP));
        return venue.getBasePrice().multiply(multiplier).setScale(4, RoundingMode.HALF_UP);
    }

    public List<VenueView> venues() {
        return properties.getFix().getVenues().stream()
                .map(v -> new VenueView(v.getId(), quote(v).toPlainString(), v.getLatencyMicros(),
                        v.getRejectRate().toPlainString(), v.getCapacity().toPlainString()))
                .toList();
    }

    public record VenueView(String id, String quote, long latencyMicros, String rejectRate, String capacity) {
    }
}
