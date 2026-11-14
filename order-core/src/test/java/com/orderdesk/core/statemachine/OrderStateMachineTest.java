package com.orderdesk.core.statemachine;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import java.util.stream.Stream;

import com.orderdesk.core.domain.Order;
import com.orderdesk.core.domain.OrderEvent;
import com.orderdesk.core.domain.OrderState;
import com.orderdesk.core.domain.OrderType;
import com.orderdesk.core.domain.Side;
import com.orderdesk.core.domain.TimeInForce;
import com.orderdesk.core.domain.TransitionResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import static org.assertj.core.api.Assertions.assertThat;

class OrderStateMachineTest {

    private final OrderStateMachine machine = new OrderStateMachine();

    private static Order order(OrderState state, String cum, String leaves) {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");
        return new Order(UUID.randomUUID(), "CO-1", null, "ACC-1", "AAPL", Side.BUY, OrderType.LIMIT,
                TimeInForce.DAY, new BigDecimal("10"), new BigDecimal("100.00"),
                new BigDecimal(leaves), new BigDecimal(cum), new BigDecimal(cum).signum() == 0
                ? new BigDecimal("0.000000") : new BigDecimal("100.000000"),
                state, null, null, now, now, 0);
    }

    static Stream<Arguments> legalTransitions() {
        return Stream.of(
                Arguments.of(order(OrderState.NEW, "0", "10"), OrderEvent.submit(), OrderState.PENDING_NEW),
                Arguments.of(order(OrderState.NEW, "0", "10"), OrderEvent.reject("risk", null), OrderState.REJECTED),
                Arguments.of(order(OrderState.PENDING_NEW, "0", "10"), OrderEvent.ack("VENUE-A"), OrderState.WORKING),
                Arguments.of(order(OrderState.PENDING_NEW, "0", "10"), OrderEvent.reject("venue", null),
                        OrderState.REJECTED),
                Arguments.of(order(OrderState.PENDING_NEW, "0", "10"), OrderEvent.expire("timeout"), OrderState.EXPIRED),
                Arguments.of(order(OrderState.WORKING, "0", "10"),
                        OrderEvent.partialFill(new BigDecimal("4"), new BigDecimal("100"), "VENUE-A"),
                        OrderState.PARTIALLY_FILLED),
                Arguments.of(order(OrderState.WORKING, "0", "10"),
                        OrderEvent.fill(new BigDecimal("10"), new BigDecimal("100"), "VENUE-A"), OrderState.FILLED),
                Arguments.of(order(OrderState.PARTIALLY_FILLED, "4", "6"),
                        OrderEvent.partialFill(new BigDecimal("3"), new BigDecimal("101"), "VENUE-A"),
                        OrderState.PARTIALLY_FILLED),
                Arguments.of(order(OrderState.PARTIALLY_FILLED, "4", "6"),
                        OrderEvent.fill(new BigDecimal("6"), new BigDecimal("101"), "VENUE-A"), OrderState.FILLED),
                Arguments.of(order(OrderState.WORKING, "0", "10"), OrderEvent.cancelRequest(),
                        OrderState.PENDING_CANCEL),
                Arguments.of(order(OrderState.PARTIALLY_FILLED, "4", "6"), OrderEvent.cancelRequest(),
                        OrderState.PENDING_CANCEL),
                Arguments.of(order(OrderState.PENDING_CANCEL, "0", "10"), OrderEvent.cancelAck("VENUE-A"),
                        OrderState.CANCELED),
                Arguments.of(order(OrderState.PENDING_CANCEL, "0", "10"), OrderEvent.cancelReject("too late", null),
                        OrderState.WORKING),
                Arguments.of(order(OrderState.PENDING_CANCEL, "4", "6"), OrderEvent.cancelReject("too late", null),
                        OrderState.PARTIALLY_FILLED),
                Arguments.of(order(OrderState.PENDING_CANCEL, "4", "6"),
                        OrderEvent.fill(new BigDecimal("6"), new BigDecimal("100"), "VENUE-A"), OrderState.FILLED),
                Arguments.of(order(OrderState.WORKING, "0", "10"),
                        OrderEvent.replaceRequest(new BigDecimal("20"), new BigDecimal("99")),
                        OrderState.PENDING_REPLACE),
                Arguments.of(order(OrderState.PARTIALLY_FILLED, "4", "6"),
                        OrderEvent.replaceRequest(new BigDecimal("20"), new BigDecimal("99")),
                        OrderState.PENDING_REPLACE),
                Arguments.of(order(OrderState.PENDING_REPLACE, "0", "10"),
                        OrderEvent.replaceAck(new BigDecimal("20"), new BigDecimal("99"), "VENUE-A"),
                        OrderState.WORKING),
                Arguments.of(order(OrderState.PENDING_REPLACE, "4", "6"),
                        OrderEvent.replaceAck(new BigDecimal("20"), new BigDecimal("99"), "VENUE-A"),
                        OrderState.PARTIALLY_FILLED),
                Arguments.of(order(OrderState.PENDING_REPLACE, "0", "10"),
                        OrderEvent.replaceReject("venue says no", null), OrderState.WORKING),
                Arguments.of(order(OrderState.PENDING_REPLACE, "0", "10"),
                        OrderEvent.fill(new BigDecimal("10"), new BigDecimal("100"), "VENUE-A"), OrderState.FILLED),
                Arguments.of(order(OrderState.WORKING, "0", "10"), OrderEvent.expire("day end"), OrderState.EXPIRED),
                Arguments.of(order(OrderState.PARTIALLY_FILLED, "4", "6"), OrderEvent.expire("day end"),
                        OrderState.EXPIRED));
    }

    static Stream<Arguments> illegalTransitions() {
        return Stream.of(
                Arguments.of(order(OrderState.NEW, "0", "10"), OrderEvent.ack("VENUE-A"), "NEW + ACK"),
                Arguments.of(order(OrderState.NEW, "0", "10"),
                        OrderEvent.fill(new BigDecimal("1"), new BigDecimal("100"), "VENUE-A"), "NEW + FILL"),
                Arguments.of(order(OrderState.NEW, "0", "10"), OrderEvent.cancelRequest(), "NEW + CANCEL_REQUEST"),
                Arguments.of(order(OrderState.PENDING_NEW, "0", "10"),
                        OrderEvent.partialFill(new BigDecimal("1"), new BigDecimal("100"), "VENUE-A"),
                        "PENDING_NEW + PARTIAL_FILL"),
                Arguments.of(order(OrderState.PENDING_NEW, "0", "10"), OrderEvent.cancelRequest(),
                        "PENDING_NEW + CANCEL_REQUEST"),
                Arguments.of(order(OrderState.WORKING, "0", "10"), OrderEvent.ack("VENUE-A"), "WORKING + ACK"),
                Arguments.of(order(OrderState.WORKING, "0", "10"), OrderEvent.cancelAck("VENUE-A"),
                        "WORKING + CANCEL_ACK"),
                Arguments.of(order(OrderState.WORKING, "0", "10"),
                        OrderEvent.replaceAck(new BigDecimal("20"), new BigDecimal("99"), "VENUE-A"),
                        "WORKING + REPLACE_ACK"),
                Arguments.of(order(OrderState.PENDING_CANCEL, "0", "10"), OrderEvent.cancelRequest(),
                        "PENDING_CANCEL + CANCEL_REQUEST"),
                Arguments.of(order(OrderState.PENDING_CANCEL, "0", "10"), OrderEvent.expire("x"),
                        "PENDING_CANCEL + EXPIRE"),
                Arguments.of(order(OrderState.PENDING_REPLACE, "0", "10"),
                        OrderEvent.replaceRequest(new BigDecimal("20"), new BigDecimal("99")),
                        "PENDING_REPLACE + REPLACE_REQUEST"),
                Arguments.of(order(OrderState.FILLED, "10", "0"), OrderEvent.cancelRequest(), "FILLED + CANCEL_REQUEST"),
                Arguments.of(order(OrderState.CANCELED, "0", "10"), OrderEvent.submit(), "CANCELED + SUBMIT"),
                Arguments.of(order(OrderState.REJECTED, "0", "10"), OrderEvent.ack("VENUE-A"), "REJECTED + ACK"),
                Arguments.of(order(OrderState.EXPIRED, "0", "10"),
                        OrderEvent.partialFill(new BigDecimal("1"), new BigDecimal("100"), "VENUE-A"),
                        "EXPIRED + PARTIAL_FILL"));
    }

    @ParameterizedTest(name = "{0} + {1} -> {2}")
    @MethodSource("legalTransitions")
    void appliesEveryLegalTransition(Order current, OrderEvent event, OrderState expected) {
        TransitionResult result = machine.apply(current, event);

        assertThat(result.applied()).as(result.reason()).isTrue();
        assertThat(result.order().state()).isEqualTo(expected);
        assertThat(result.order().id()).isEqualTo(current.id());
        assertThat(result.order().clientOrderId()).isEqualTo(current.clientOrderId());
    }

    @ParameterizedTest(name = "rejects {2}")
    @MethodSource("illegalTransitions")
    void rejectsIllegalTransitionsWithReason(Order current, OrderEvent event, String expectedFragment) {
        TransitionResult result = machine.apply(current, event);

        assertThat(result.applied()).isFalse();
        assertThat(result.reason()).contains(expectedFragment);
        assertThat(result.order()).isSameAs(current);
    }

    @Test
    void cancelAckCancelsTheRemainingLeaves() {
        Order current = order(OrderState.PENDING_CANCEL, "4", "6");

        TransitionResult result = machine.apply(current, OrderEvent.cancelAck("VENUE-A"));

        assertThat(result.order().state()).isEqualTo(OrderState.CANCELED);
        assertThat(result.order().leavesQty()).isEqualByComparingTo("0");
        assertThat(result.order().cumQty()).isEqualByComparingTo("4");
    }

    @Test
    void replaceAckRecomputesLeavesFromNewQuantity() {
        Order current = order(OrderState.PENDING_REPLACE, "4", "6");

        TransitionResult result = machine.apply(current,
                OrderEvent.replaceAck(new BigDecimal("15"), new BigDecimal("101.25"), "VENUE-A"));

        assertThat(result.order().qty()).isEqualByComparingTo("15");
        assertThat(result.order().leavesQty()).isEqualByComparingTo("11");
        assertThat(result.order().cumQty()).isEqualByComparingTo("4");
        assertThat(result.order().limitPrice()).isEqualByComparingTo("101.25");
    }

    @Test
    void replacingBelowFilledQuantityIsRejected() {
        Order current = order(OrderState.PENDING_REPLACE, "4", "6");

        TransitionResult result = machine.apply(current,
                OrderEvent.replaceAck(new BigDecimal("3"), new BigDecimal("100"), "VENUE-A"));

        assertThat(result.applied()).isFalse();
        assertThat(result.reason()).contains("must exceed cumulative");
    }

    @Test
    void missingEventIsRejected() {
        TransitionResult result = machine.apply(order(OrderState.NEW, "0", "10"), null);

        assertThat(result.applied()).isFalse();
        assertThat(result.reason()).contains("missing order event");
    }
}
