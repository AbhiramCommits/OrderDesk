package com.orderdesk.core.routing;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.orderdesk.core.domain.Order;
import com.orderdesk.core.domain.OrderState;
import com.orderdesk.core.domain.OrderType;
import com.orderdesk.core.domain.Side;
import com.orderdesk.core.domain.TimeInForce;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RouterTest {

    private static Order order(Side side, String qty) {
        Instant now = Instant.now();
        return new Order(UUID.randomUUID(), "CO-R", null, "ACC-1", "AAPL", side, OrderType.LIMIT,
                TimeInForce.DAY, new BigDecimal(qty), new BigDecimal("100.05"),
                new BigDecimal(qty), BigDecimal.ZERO, BigDecimal.ZERO, OrderState.WORKING, null, null,
                now, now, 0);
    }

    private static VenueSnapshot venue(String id, String price, long latency, String reject, String capacity) {
        return new VenueSnapshot(id, new BigDecimal(price), latency, new BigDecimal(reject),
                new BigDecimal(capacity));
    }

    private static List<VenueSnapshot> venues() {
        return List.of(
                venue("VENUE-A", "100.00", 12_000, "0.02", "400"),
                venue("VENUE-B", "100.03", 6_000, "0.03", "300"),
                venue("VENUE-C", "99.98", 25_000, "0.08", "200"));
    }

    @Test
    void bestPriceSweepsCheapestVenueFirstAndRespectsCapacity() {
        List<ChildOrderSlice> slices = new BestPriceRouter().route(order(Side.BUY, "500"),
                new BigDecimal("500"), new BigDecimal("100.05"), venues(), 3);

        assertThat(slices).extracting(ChildOrderSlice::venueId).containsExactly("VENUE-C", "VENUE-A");
        assertThat(slices.get(0).qty()).isEqualByComparingTo("200");
        assertThat(slices.get(1).qty()).isEqualByComparingTo("300");
        BigDecimal total = slices.stream().map(ChildOrderSlice::qty)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(total).isEqualByComparingTo("500");
    }

    @Test
    void bestPriceSkipsVenuesOutsideTheLimit() {
        List<ChildOrderSlice> slices = new BestPriceRouter().route(order(Side.BUY, "500"),
                new BigDecimal("500"), new BigDecimal("99.99"), venues(), 3);

        assertThat(slices).extracting(ChildOrderSlice::venueId).containsExactly("VENUE-C");
        assertThat(slices.get(0).qty()).isEqualByComparingTo("200");
    }

    @Test
    void bestPriceUsesHighestPriceForSellOrders() {
        List<ChildOrderSlice> slices = new BestPriceRouter().route(order(Side.SELL, "100"),
                new BigDecimal("100"), new BigDecimal("99.95"), venues(), 3);

        assertThat(slices.get(0).venueId()).isEqualTo("VENUE-B");
        assertThat(slices.get(0).qty()).isEqualByComparingTo("100");
    }

    @Test
    void latencyWeightedSplitsProportionally() {
        List<VenueSnapshot> equalCapacity = List.of(
                venue("VENUE-A", "100.00", 10_000, "0", "1000"),
                venue("VENUE-B", "100.00", 20_000, "0", "1000"),
                venue("VENUE-C", "100.00", 40_000, "0", "1000"));

        List<ChildOrderSlice> slices = new LatencyWeightedSplitRouter().route(order(Side.BUY, "700"),
                new BigDecimal("700"), new BigDecimal("100.05"), equalCapacity, 3);

        assertThat(slices).extracting(ChildOrderSlice::venueId)
                .containsExactly("VENUE-A", "VENUE-B", "VENUE-C");
        assertThat(slices.get(0).qty()).isEqualByComparingTo("400");
        assertThat(slices.get(1).qty()).isEqualByComparingTo("200");
        assertThat(slices.get(2).qty()).isEqualByComparingTo("100");
    }

    @Test
    void latencyWeightedPenalisesRejects() {
        List<VenueSnapshot> biased = List.of(
                venue("FAST-BAD", "100.00", 1_000, "1.0", "1000"),
                venue("SLOW-GOOD", "100.00", 10_000, "0", "1000"));

        List<ChildOrderSlice> slices = new LatencyWeightedSplitRouter().route(order(Side.BUY, "100"),
                new BigDecimal("100"), new BigDecimal("100.05"), biased, 3);

        assertThat(slices).extracting(ChildOrderSlice::venueId).containsExactly("SLOW-GOOD");
    }

    @Test
    void everyStrategyCapsAtMaxChildOrders() {
        List<ChildOrderSlice> slices = new BestPriceRouter().route(order(Side.BUY, "900"),
                new BigDecimal("900"), new BigDecimal("100.05"), venues(), 1);

        assertThat(slices).hasSize(1);
    }

    @Test
    void rerouteExcludesTheFailedVenueAndSplitsTheRemainder() {
        List<ChildOrderSlice> slices = new BestPriceRouter().reroute(order(Side.BUY, "100"),
                new BigDecimal("100"), new BigDecimal("100.05"), venues(), Set.of("VENUE-C"), 3);

        assertThat(slices).isNotEmpty();
        assertThat(slices).extracting(ChildOrderSlice::venueId).doesNotContain("VENUE-C");
        assertThat(slices.get(0).venueId()).isEqualTo("VENUE-A");
        assertThat(slices.get(0).qty()).isEqualByComparingTo("100");
    }

    @Test
    void noEligibleVenueProducesNoSlices() {
        List<ChildOrderSlice> slices = new BestPriceRouter().route(order(Side.BUY, "100"),
                new BigDecimal("100"), new BigDecimal("90.00"), venues(), 3);

        assertThat(slices).isEmpty();
    }

    @Test
    void capacityShortfallReturnsOnlyWhatCanBeFilled() {
        List<VenueSnapshot> thin = List.of(venue("ONLY", "100.00", 1_000, "0", "30"));

        List<ChildOrderSlice> slices = new BestPriceRouter().route(order(Side.BUY, "100"),
                new BigDecimal("100"), new BigDecimal("100.05"), thin, 3);

        assertThat(slices).hasSize(1);
        assertThat(slices.get(0).qty()).isEqualByComparingTo("30");
    }
}
