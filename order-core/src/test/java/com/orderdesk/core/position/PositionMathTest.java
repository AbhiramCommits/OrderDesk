package com.orderdesk.core.position;

import java.math.BigDecimal;

import com.orderdesk.core.domain.Side;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PositionMathTest {

    @Test
    void longPositionFlattensAndTurnsShortWithRealizedPnl() {
        PositionMath.PositionState state = PositionMath.PositionState.flat();

        state = PositionMath.apply(state, Side.BUY, new BigDecimal("100"), new BigDecimal("10.00"));
        assertThat(state.netQty()).isEqualByComparingTo("100");
        assertThat(state.avgPx()).isEqualByComparingTo("10.00");

        state = PositionMath.apply(state, Side.SELL, new BigDecimal("40"), new BigDecimal("12.00"));
        assertThat(state.netQty()).isEqualByComparingTo("60");
        assertThat(state.avgPx()).isEqualByComparingTo("10.00");
        assertThat(state.realizedPnl()).isEqualByComparingTo("80.00");

        state = PositionMath.apply(state, Side.SELL, new BigDecimal("60"), new BigDecimal("9.00"));
        assertThat(state.netQty()).isEqualByComparingTo("0");
        assertThat(state.avgPx()).isEqualByComparingTo("0");
        assertThat(state.realizedPnl()).isEqualByComparingTo("20.00");

        state = PositionMath.apply(state, Side.SELL, new BigDecimal("60"), new BigDecimal("9.00"));
        assertThat(state.netQty()).isEqualByComparingTo("-60");
        assertThat(state.avgPx()).isEqualByComparingTo("9.00");
        assertThat(state.realizedPnl()).isEqualByComparingTo("20.00");

        state = PositionMath.apply(state, Side.BUY, new BigDecimal("20"), new BigDecimal("8.00"));
        assertThat(state.netQty()).isEqualByComparingTo("-40");
        assertThat(state.avgPx()).isEqualByComparingTo("9.00");
        assertThat(state.realizedPnl()).isEqualByComparingTo("40.00");
    }

    @Test
    void addingToLongWeightedAveragePrice() {
        PositionMath.PositionState state = PositionMath.apply(PositionMath.PositionState.flat(), Side.BUY,
                new BigDecimal("100"), new BigDecimal("10.00"));
        state = PositionMath.apply(state, Side.BUY, new BigDecimal("100"), new BigDecimal("12.00"));

        assertThat(state.netQty()).isEqualByComparingTo("200");
        assertThat(state.avgPx()).isEqualByComparingTo("11.00");
        assertThat(state.realizedPnl()).isEqualByComparingTo("0");
    }

    @Test
    void shortCoverRealizesPnl() {
        PositionMath.PositionState state = PositionMath.apply(PositionMath.PositionState.flat(), Side.SELL,
                new BigDecimal("50"), new BigDecimal("20.00"));
        state = PositionMath.apply(state, Side.BUY, new BigDecimal("50"), new BigDecimal("17.50"));

        assertThat(state.netQty()).isEqualByComparingTo("0");
        assertThat(state.realizedPnl()).isEqualByComparingTo("125.00");
    }

    @Test
    void flipFromLongToShortOpensNewAverageAtTradePrice() {
        PositionMath.PositionState state = PositionMath.apply(PositionMath.PositionState.flat(), Side.BUY,
                new BigDecimal("10"), new BigDecimal("100.00"));
        state = PositionMath.apply(state, Side.SELL, new BigDecimal("25"), new BigDecimal("110.00"));

        assertThat(state.netQty()).isEqualByComparingTo("-15");
        assertThat(state.avgPx()).isEqualByComparingTo("110.00");
        assertThat(state.realizedPnl()).isEqualByComparingTo("100.00");
    }

    @Test
    void unrealizedIsMarkMinusAverageTimesNet() {
        PositionMath.PositionState longPosition = new PositionMath.PositionState(new BigDecimal("100"),
                new BigDecimal("10.00"), BigDecimal.ZERO);
        assertThat(PositionMath.unrealized(longPosition, new BigDecimal("11.00"))).isEqualByComparingTo("100");

        PositionMath.PositionState shortPosition = new PositionMath.PositionState(new BigDecimal("-40"),
                new BigDecimal("9.00"), BigDecimal.ZERO);
        assertThat(PositionMath.unrealized(shortPosition, new BigDecimal("7.00"))).isEqualByComparingTo("80");
    }
}
