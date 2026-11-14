package com.orderdesk.core.risk;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import com.orderdesk.core.domain.OrderRequest;
import com.orderdesk.core.domain.OrderState;
import com.orderdesk.core.domain.OrderType;
import com.orderdesk.core.domain.Side;
import com.orderdesk.core.domain.TimeInForce;

final class RiskFixtures {

    private RiskFixtures() {
    }

    static RiskLimit limit(String maxNotional, String maxPosition, String maxQty, String fatFingerBps) {
        return new RiskLimit("ACC-1", "AAPL", new BigDecimal(maxNotional), new BigDecimal(maxPosition),
                new BigDecimal(maxQty), new BigDecimal(fatFingerBps), true);
    }

    static OrderRequest request(Side side, String qty, String price) {
        return new OrderRequest("CO-NEW", "ACC-1", "AAPL", side, OrderType.LIMIT, TimeInForce.DAY,
                new BigDecimal(qty), new BigDecimal(price));
    }

    static RiskContext context(OrderRequest request, RiskLimit limit) {
        return context(request, limit, BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("100.00"),
                false, false, List.of());
    }

    static RiskContext context(OrderRequest request, RiskLimit limit, BigDecimal position, BigDecimal working,
                               BigDecimal reference, boolean globalKill, boolean accountKill,
                               List<RiskContext.RecentOrder> recent) {
        return new RiskContext(request, limit, position, working, reference, globalKill, accountKill,
                recent, Instant.parse("2026-01-01T12:00:00Z"), Duration.ofSeconds(5));
    }

    static RiskContext.RecentOrder recent(String id, Side side, String qty, String price, OrderState state,
                                          int secondsAgo) {
        return new RiskContext.RecentOrder(id, side, new BigDecimal(qty), new BigDecimal(price), state,
                Instant.parse("2026-01-01T12:00:00Z").minusSeconds(secondsAgo));
    }
}
