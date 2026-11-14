package com.orderdesk.service.fix;

import java.math.BigDecimal;
import java.util.List;

import com.orderdesk.core.domain.Order;
import com.orderdesk.core.routing.ChildOrderSlice;
import com.orderdesk.core.routing.SmartOrderRouter;
import com.orderdesk.service.config.OrderDeskProperties;
import com.orderdesk.service.order.OrderDispatcher;
import com.orderdesk.service.routing.ChildOrderTracker;
import com.orderdesk.service.routing.VenueCatalog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * FIX-backed order dispatcher: the smart router turns the parent order into
 * capacity-aware child slices across the simulated venues.
 */
@Component
@ConditionalOnProperty(name = "orderdesk.fix.enabled", havingValue = "true", matchIfMissing = true)
public class FixOrderDispatcher implements OrderDispatcher {

    private static final Logger log = LoggerFactory.getLogger(FixOrderDispatcher.class);

    private final FixVenueClient client;
    private final OrderDeskProperties properties;
    private final SmartOrderRouter router;
    private final VenueCatalog catalog;
    private final ChildOrderTracker tracker;

    public FixOrderDispatcher(FixVenueClient client, OrderDeskProperties properties, SmartOrderRouter router,
                              VenueCatalog catalog, ChildOrderTracker tracker) {
        this.client = client;
        this.properties = properties;
        this.router = router;
        this.catalog = catalog;
        this.tracker = tracker;
    }

    @Override
    public void dispatch(Order order, BigDecimal limitPrice) {
        List<ChildOrderSlice> slices = router.route(order, order.qty(), limitPrice, catalog.snapshots(),
                properties.getRouter().getMaxChildOrders());
        if (slices.isEmpty()) {
            log.warn("no venue crosses {} for order {} - left pending", limitPrice, order.clientOrderId());
            return;
        }
        for (ChildOrderSlice slice : slices) {
            String childId = client.nextChildId(order.id(), slice.venueId());
            BigDecimal childLimit = limitPrice != null ? limitPrice : slice.price();
            boolean sent = client.sendNew(slice.venueId(), order, childId, childLimit, slice.qty());
            if (sent) {
                tracker.add(order.id(), slice.venueId(), slice.qty());
            }
        }
        log.info("routed order {} qty={} as {}", order.clientOrderId(), order.qty(),
                slices.stream().map(s -> s.venueId() + ":" + s.qty().stripTrailingZeros().toPlainString()).toList());
    }

    @Override
    public void cancel(Order order) {
        client.sendCancel(order);
    }

    @Override
    public void replace(Order order, BigDecimal newQty, BigDecimal newLimitPrice) {
        client.sendReplace(order, newQty, newLimitPrice);
    }

    @Override
    public List<VenueStatus> venueStatus() {
        return client.status();
    }
}
