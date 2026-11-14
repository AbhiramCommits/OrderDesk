package com.orderdesk.core.statemachine;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import com.orderdesk.core.domain.Order;
import com.orderdesk.core.domain.OrderEvent;
import com.orderdesk.core.domain.OrderState;
import com.orderdesk.core.domain.OrderType;
import com.orderdesk.core.domain.Side;
import com.orderdesk.core.domain.TimeInForce;
import com.orderdesk.core.domain.TransitionResult;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class FillMathTest {

    private final OrderStateMachine machine = new OrderStateMachine();

    private static Order working(String qty) {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        return new Order(UUID.randomUUID(), "CO-FILL", null, "ACC-1", "AAPL", Side.BUY, OrderType.LIMIT,
                TimeInForce.DAY, new BigDecimal(qty), new BigDecimal("100.00"),
                new BigDecimal(qty), BigDecimal.ZERO.setScale(4), BigDecimal.ZERO.setScale(6),
                OrderState.WORKING, null, null, now, now, 0);
    }

    @Test
    void partialFillsAccumulateAndWeightAveragePrice() {
        Order order = working("100");

        TransitionResult first = machine.apply(order,
                OrderEvent.partialFill(new BigDecimal("40"), new BigDecimal("100.00"), "VENUE-A"));
        assertThat(first.order().state()).isEqualTo(OrderState.PARTIALLY_FILLED);
        assertThat(first.order().cumQty()).isEqualByComparingTo("40");
        assertThat(first.order().leavesQty()).isEqualByComparingTo("60");
        assertThat(first.order().avgPx()).isEqualByComparingTo("100.00");

        TransitionResult second = machine.apply(first.order(),
                OrderEvent.partialFill(new BigDecimal("60"), new BigDecimal("101.00"), "VENUE-B"));
        assertThat(second.order().state()).isEqualTo(OrderState.FILLED);
        assertThat(second.order().cumQty()).isEqualByComparingTo("100");
        assertThat(second.order().leavesQty()).isEqualByComparingTo("0");
        assertThat(second.order().avgPx()).isEqualByComparingTo("100.60");
    }

    @Test
    void averagePriceUsesVolumeWeightingAcrossThreeFills() {
        Order order = working("300");

        Order afterFirst = machine.apply(order,
                OrderEvent.partialFill(new BigDecimal("100"), new BigDecimal("10.00"), "VENUE-A")).order();
        Order afterSecond = machine.apply(afterFirst,
                OrderEvent.partialFill(new BigDecimal("100"), new BigDecimal("10.50"), "VENUE-A")).order();
        TransitionResult third = machine.apply(afterSecond,
                OrderEvent.partialFill(new BigDecimal("100"), new BigDecimal("11.00"), "VENUE-A"));

        assertThat(third.order().cumQty()).isEqualByComparingTo("300");
        assertThat(third.order().avgPx()).isEqualByComparingTo("10.50");
        assertThat(third.order().state()).isEqualTo(OrderState.FILLED);
    }

    @Test
    void overfillIsRejectedAndOrderUnchanged() {
        Order order = working("10");

        TransitionResult result = machine.apply(order,
                OrderEvent.fill(new BigDecimal("11"), new BigDecimal("100"), "VENUE-A"));

        assertThat(result.applied()).isFalse();
        assertThat(result.reason()).contains("overfill");
        assertThat(result.order()).isSameAs(order);
        assertThat(result.order().leavesQty()).isEqualByComparingTo("10");
        assertThat(result.order().state()).isEqualTo(OrderState.WORKING);
    }

    @Test
    void fillOnAlreadyPartialOrderCannotExceedLeaves() {
        Order order = machine.apply(working("10"),
                OrderEvent.partialFill(new BigDecimal("8"), new BigDecimal("100"), "VENUE-A")).order();

        TransitionResult result = machine.apply(order,
                OrderEvent.fill(new BigDecimal("3"), new BigDecimal("100"), "VENUE-A"));

        assertThat(result.applied()).isFalse();
        assertThat(result.reason()).contains("overfill");
        assertThat(result.order().cumQty()).isEqualByComparingTo("8");
    }

    @Test
    void zeroAndNegativeFillQuantitiesAreRejected() {
        TransitionResult zero = machine.apply(working("10"),
                OrderEvent.partialFill(BigDecimal.ZERO, new BigDecimal("100"), "VENUE-A"));
        TransitionResult negative = machine.apply(working("10"),
                OrderEvent.partialFill(new BigDecimal("-1"), new BigDecimal("100"), "VENUE-A"));

        assertThat(zero.applied()).isFalse();
        assertThat(zero.reason()).contains("positive");
        assertThat(negative.applied()).isFalse();
        assertThat(negative.reason()).contains("positive");
    }

    @Test
    void nonPositiveFillPriceIsRejected() {
        TransitionResult result = machine.apply(working("10"),
                OrderEvent.partialFill(new BigDecimal("1"), BigDecimal.ZERO, "VENUE-A"));

        assertThat(result.applied()).isFalse();
        assertThat(result.reason()).contains("price must be positive");
    }

    @Test
    void replayingTheSameFillTwiceOnTheResultingSnapshotIsOverfill() {
        Order work = working("10");
        Order filled = machine.apply(work,
                OrderEvent.fill(new BigDecimal("10"), new BigDecimal("100"), "VENUE-A")).order();

        TransitionResult replay = machine.apply(filled,
                OrderEvent.fill(new BigDecimal("10"), new BigDecimal("100"), "VENUE-A"));

        assertThat(replay.applied()).isFalse();
    }
}
