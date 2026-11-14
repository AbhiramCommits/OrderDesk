package com.orderdesk.service.risk;

import java.time.Instant;
import java.util.List;

import com.orderdesk.core.domain.OrderRequest;
import com.orderdesk.core.risk.RiskContext;
import com.orderdesk.core.risk.RiskEngine;
import com.orderdesk.core.risk.RiskLimit;
import com.orderdesk.core.risk.RiskRejectReason;
import com.orderdesk.service.config.OrderDeskProperties;
import com.orderdesk.service.persistence.OrderRepository;
import com.orderdesk.service.persistence.PositionRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Service;

/** Builds the risk context from live state and runs the pre-trade engine. */
@Service
public class RiskService {

    private final RiskEngine engine = com.orderdesk.core.risk.RiskCheck.defaultEngine();
    private final RiskLimitService limits;
    private final PositionRepository positions;
    private final OrderRepository orders;
    private final ReferencePriceService referencePrices;
    private final KillSwitchService killSwitch;
    private final OrderDeskProperties properties;
    private final RiskRejectRegistry rejectRegistry;
    private final Timer riskTimer;
    private final MeterRegistry meterRegistry;

    public RiskService(RiskLimitService limits, PositionRepository positions, OrderRepository orders,
                       ReferencePriceService referencePrices, KillSwitchService killSwitch,
                       OrderDeskProperties properties, RiskRejectRegistry rejectRegistry,
                       MeterRegistry meterRegistry) {
        this.limits = limits;
        this.positions = positions;
        this.orders = orders;
        this.referencePrices = referencePrices;
        this.killSwitch = killSwitch;
        this.properties = properties;
        this.rejectRegistry = rejectRegistry;
        this.meterRegistry = meterRegistry;
        this.riskTimer = Timer.builder("orderdesk.risk.check.latency")
                .description("Pre-trade risk evaluation latency")
                .publishPercentileHistogram()
                .register(meterRegistry);
    }

    public RiskEngine.RiskDecision evaluate(OrderRequest request) {
        long start = System.nanoTime();
        try {
            RiskLimit limit = limits.limitFor(request.account(), request.symbol());
            var position = positions.find(request.account(), request.symbol());
            var liveOrders = orders.findLive(request.account(), request.symbol());
            List<RiskContext.RecentOrder> recent = liveOrders.stream()
                    .filter(o -> !o.clientOrderId().equals(request.clientOrderId()))
                    .map(o -> new RiskContext.RecentOrder(o.clientOrderId(), o.side(), o.qty(), o.limitPrice(),
                            o.state(), o.createdAt()))
                    .toList();
            var recentFromDb = orders.findRecent(request.account(), request.symbol(),
                    Instant.now().minusSeconds(properties.getRisk().getDuplicateWindowSeconds()));
            List<RiskContext.RecentOrder> allRecent = new java.util.ArrayList<>(recent);
            for (var o : recentFromDb) {
                if (allRecent.stream().noneMatch(r -> r.clientOrderId().equals(o.clientOrderId()))
                        && !o.clientOrderId().equals(request.clientOrderId())) {
                    allRecent.add(new RiskContext.RecentOrder(o.clientOrderId(), o.side(), o.qty(),
                            o.limitPrice(), o.state(), o.createdAt()));
                }
            }
            var workingQty = liveOrders.stream()
                    .filter(o -> !o.clientOrderId().equals(request.clientOrderId()))
                    .filter(o -> o.state().isLive())
                    .map(o -> o.side() == com.orderdesk.core.domain.Side.BUY ? o.leavesQty() : o.leavesQty().negate())
                    .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);

            RiskContext context = new RiskContext(request, limit,
                    position.map(PositionRepository.PositionRow::netQty).orElse(java.math.BigDecimal.ZERO),
                    workingQty, referencePrices.price(request.symbol()),
                    killSwitch.isGlobalEnabled(), killSwitch.isAccountBlocked(request.account()),
                    allRecent, Instant.now(),
                    java.time.Duration.ofSeconds(properties.getRisk().getDuplicateWindowSeconds()));

            var decision = engine.evaluate(context);
            if (!decision.accepted()) {
                rejectRegistry.record(decision.reject().reason());
                Counter.builder("orderdesk.orders.rejected")
                        .tag("reason", decision.reject().reason().name())
                        .register(meterRegistry)
                        .increment();
            }
            return decision;
        } finally {
            riskTimer.record(System.nanoTime() - start, java.util.concurrent.TimeUnit.NANOSECONDS);
        }
    }

    public List<String> checks() {
        return engine.checkNames();
    }

    public record RejectView(String reason, String text) {
        public static RejectView of(RiskRejectReason reason, String text) {
            return new RejectView(reason.name(), text);
        }
    }
}
