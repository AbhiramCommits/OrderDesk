package com.orderdesk.core.risk;

import java.math.BigDecimal;
import java.util.List;

import com.orderdesk.core.domain.OrderRequest;
import com.orderdesk.core.domain.Side;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RiskChecksTest {

    private final RiskLimit limit = RiskFixtures.limit("50000", "1000", "500", "300");

    @Test
    void orderSizeAcceptsWithinLimits() {
        assertThat(new OrderSizeCheck().check(RiskFixtures.context(
                RiskFixtures.request(Side.BUY, "100", "100.00"), limit))).isEmpty();
    }

    @Test
    void orderSizeRejectsQuantityAboveMax() {
        var reject = new OrderSizeCheck().check(RiskFixtures.context(
                RiskFixtures.request(Side.BUY, "501", "100.00"), limit));
        assertThat(reject).isPresent();
        assertThat(reject.get().reason()).isEqualTo(RiskRejectReason.MAX_ORDER_QTY);
        assertThat(reject.get().fixText()).contains("RISK_REJECT MAX_ORDER_QTY").contains("501");
    }

    @Test
    void orderSizeRejectsNotionalAboveMax() {
        var reject = new OrderSizeCheck().check(RiskFixtures.context(
                RiskFixtures.request(Side.BUY, "500", "100.10"), limit));
        assertThat(reject).isPresent();
        assertThat(reject.get().reason()).isEqualTo(RiskRejectReason.MAX_ORDER_NOTIONAL);
    }

    @Test
    void orderSizeRejectsDisabledLimit() {
        RiskLimit disabled = new RiskLimit("ACC-1", "AAPL", new BigDecimal("50000"), new BigDecimal("1000"),
                new BigDecimal("500"), new BigDecimal("300"), false);
        var reject = new OrderSizeCheck().check(RiskFixtures.context(
                RiskFixtures.request(Side.BUY, "10", "100.00"), disabled));
        assertThat(reject).isPresent();
        assertThat(reject.get().reason()).isEqualTo(RiskRejectReason.TRADING_DISABLED);
    }

    @Test
    void orderSizeWithoutLimitPasses() {
        assertThat(new OrderSizeCheck().check(RiskFixtures.context(
                RiskFixtures.request(Side.BUY, "1000000", "100.00"), null))).isEmpty();
    }

    @Test
    void positionLimitAcceptsProjectedInsideCap() {
        var context = RiskFixtures.context(RiskFixtures.request(Side.BUY, "100", "100.00"), limit,
                new BigDecimal("500"), new BigDecimal("300"), new BigDecimal("100.00"), false, false, List.of());
        assertThat(new PositionLimitCheck().check(context)).isEmpty();
    }

    @Test
    void positionLimitRejectsProjectedLong() {
        var context = RiskFixtures.context(RiskFixtures.request(Side.BUY, "300", "100.00"), limit,
                new BigDecimal("500"), new BigDecimal("300"), new BigDecimal("100.00"), false, false, List.of());
        var reject = new PositionLimitCheck().check(context);
        assertThat(reject).isPresent();
        assertThat(reject.get().reason()).isEqualTo(RiskRejectReason.POSITION_LIMIT);
    }

    @Test
    void positionLimitRejectsProjectedShort() {
        var context = RiskFixtures.context(RiskFixtures.request(Side.SELL, "500", "100.00"), limit,
                new BigDecimal("-600"), BigDecimal.ZERO, new BigDecimal("100.00"), false, false, List.of());
        assertThat(new PositionLimitCheck().check(context)).isPresent();
    }

    @Test
    void fatFingerAcceptsPriceNearReference() {
        assertThat(new FatFingerCheck().check(RiskFixtures.context(
                RiskFixtures.request(Side.BUY, "10", "102.00"), limit))).isEmpty();
    }

    @Test
    void fatFingerRejectsPriceFarFromReference() {
        var reject = new FatFingerCheck().check(RiskFixtures.context(
                RiskFixtures.request(Side.BUY, "10", "110.00"), limit));
        assertThat(reject).isPresent();
        assertThat(reject.get().reason()).isEqualTo(RiskRejectReason.FAT_FINGER);
        assertThat(reject.get().detail()).contains("1000");
    }

    @Test
    void fatFingerSkipsMarketOrdersAndMissingReference() {
        OrderRequest market = new OrderRequest("CO-MKT", "ACC-1", "AAPL", Side.BUY,
                com.orderdesk.core.domain.OrderType.MARKET, com.orderdesk.core.domain.TimeInForce.DAY,
                new BigDecimal("10"), null);
        assertThat(new FatFingerCheck().check(RiskFixtures.context(market, limit))).isEmpty();
        assertThat(new FatFingerCheck().check(RiskFixtures.context(
                RiskFixtures.request(Side.BUY, "10", "110.00"), limit, BigDecimal.ZERO, BigDecimal.ZERO,
                null, false, false, List.of()))).isEmpty();
    }

    @Test
    void duplicateOrderWithinWindowIsRejected() {
        var context = RiskFixtures.context(RiskFixtures.request(Side.BUY, "100", "100.00"), limit,
                BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("100.00"), false, false,
                List.of(RiskFixtures.recent("CO-OTHER", Side.BUY, "100", "100.00",
                        com.orderdesk.core.domain.OrderState.FILLED, 1)));
        var reject = new DuplicateOrderCheck().check(context);
        assertThat(reject).isPresent();
        assertThat(reject.get().reason()).isEqualTo(RiskRejectReason.DUPLICATE_ORDER);
    }

    @Test
    void duplicateOrderOutsideWindowPasses() {
        var context = RiskFixtures.context(RiskFixtures.request(Side.BUY, "100", "100.00"), limit,
                BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("100.00"), false, false,
                List.of(RiskFixtures.recent("CO-OLD", Side.BUY, "100", "100.00",
                        com.orderdesk.core.domain.OrderState.FILLED, 30)));
        assertThat(new DuplicateOrderCheck().check(context)).isEmpty();
    }

    @Test
    void selfCrossAgainstWorkingOppositeOrderIsRejected() {
        var context = RiskFixtures.context(RiskFixtures.request(Side.BUY, "50", "100.00"), limit,
                BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("100.00"), false, false,
                List.of(RiskFixtures.recent("CO-SELL", Side.SELL, "100", "99.50",
                        com.orderdesk.core.domain.OrderState.WORKING, 1)));
        var reject = new DuplicateOrderCheck().check(context);
        assertThat(reject).isPresent();
        assertThat(reject.get().reason()).isEqualTo(RiskRejectReason.SELF_CROSS);
    }

    @Test
    void nonCrossingWorkingOrderIsAllowed() {
        var context = RiskFixtures.context(RiskFixtures.request(Side.BUY, "50", "99.00"), limit,
                BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("100.00"), false, false,
                List.of(RiskFixtures.recent("CO-SELL", Side.SELL, "100", "99.50",
                        com.orderdesk.core.domain.OrderState.WORKING, 1)));
        assertThat(new DuplicateOrderCheck().check(context)).isEmpty();
    }

    @Test
    void killSwitchRejectsGlobalAndAccount() {
        OrderRequest request = RiskFixtures.request(Side.BUY, "10", "100.00");
        assertThat(new KillSwitchCheck().check(RiskFixtures.context(request, limit, BigDecimal.ZERO,
                BigDecimal.ZERO, new BigDecimal("100.00"), true, false, List.of())).orElseThrow().reason())
                .isEqualTo(RiskRejectReason.KILL_SWITCH_GLOBAL);
        assertThat(new KillSwitchCheck().check(RiskFixtures.context(request, limit, BigDecimal.ZERO,
                BigDecimal.ZERO, new BigDecimal("100.00"), false, true, List.of())).orElseThrow().reason())
                .isEqualTo(RiskRejectReason.KILL_SWITCH_ACCOUNT);
        assertThat(new KillSwitchCheck().check(RiskFixtures.context(request, limit))).isEmpty();
    }

    @Test
    void engineRunsChecksInOrderAndReportsTheFailingCheck() {
        RiskEngine engine = RiskCheck.defaultEngine();
        OrderRequest oversized = RiskFixtures.request(Side.BUY, "600", "100.00");
        RiskEngine.RiskDecision decision = engine.evaluate(RiskFixtures.context(oversized, limit,
                BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("100.00"), true, false, List.of()));
        assertThat(decision.accepted()).isFalse();
        assertThat(decision.failedCheck()).isEqualTo("order-size");
        assertThat(decision.reject().reason()).isEqualTo(RiskRejectReason.MAX_ORDER_QTY);
        assertThat(engine.checkNames()).containsExactly("order-size", "position-limit", "fat-finger",
                "duplicate-self-cross", "kill-switch");
    }

    @Test
    void engineAcceptsAValidOrder() {
        RiskEngine.RiskDecision decision = RiskCheck.defaultEngine().evaluate(
                RiskFixtures.context(RiskFixtures.request(Side.BUY, "10", "100.00"), limit));
        assertThat(decision.accepted()).isTrue();
        assertThat(decision.reject()).isNull();
    }
}
