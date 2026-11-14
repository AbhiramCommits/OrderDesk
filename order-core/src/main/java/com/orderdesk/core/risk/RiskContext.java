package com.orderdesk.core.risk;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

import com.orderdesk.core.domain.OrderRequest;
import com.orderdesk.core.domain.OrderState;
import com.orderdesk.core.domain.Side;

/**
 * Everything a pre-trade check may inspect. The service layer builds this from
 * the live position, working orders, recent order history and kill switches.
 */
public record RiskContext(
        OrderRequest request,
        RiskLimit limit,
        BigDecimal positionQty,
        BigDecimal workingQty,
        BigDecimal referencePrice,
        boolean globalKillSwitch,
        boolean accountKillSwitch,
        List<RecentOrder> recentOrders,
        Instant now,
        Duration duplicateWindow) {

    public RiskContext {
        positionQty = positionQty == null ? BigDecimal.ZERO : positionQty;
        workingQty = workingQty == null ? BigDecimal.ZERO : workingQty;
        recentOrders = recentOrders == null ? List.of() : recentOrders;
        now = now == null ? Instant.now() : now;
        duplicateWindow = duplicateWindow == null ? Duration.ofSeconds(5) : duplicateWindow;
    }

    /** Signed quantity this new order would add. */
    public BigDecimal signedOrderQty() {
        return request.side() == Side.BUY ? request.qty() : request.qty().negate();
    }

    public record RecentOrder(String clientOrderId, Side side, BigDecimal qty, BigDecimal limitPrice,
                              OrderState state, Instant createdAt) {
    }
}
