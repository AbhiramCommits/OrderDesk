package com.orderdesk.service.routing;

import java.math.BigDecimal;
import java.util.List;

import com.orderdesk.core.domain.ExecutionReport;
import com.orderdesk.core.domain.Order;
import com.orderdesk.core.domain.OrderState;
import com.orderdesk.core.routing.ChildOrderSlice;
import com.orderdesk.core.routing.SmartOrderRouter;
import com.orderdesk.service.config.OrderDeskProperties;
import com.orderdesk.service.fix.FixVenueClient;
import com.orderdesk.service.order.OrderService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * Applies venue execution reports to the parent order and re-routes the
 * unfilled remainder when a venue rejects its slice.
 */
@Component
public class VenueExecutionHandler {

    private static final Logger log = LoggerFactory.getLogger(VenueExecutionHandler.class);

    private final OrderService orderService;
    private final SmartOrderRouter router;
    private final VenueCatalog catalog;
    private final ChildOrderTracker tracker;
    private final OrderDeskProperties properties;
    private final ObjectProvider<FixVenueClient> venueClient;

    public VenueExecutionHandler(OrderService orderService, SmartOrderRouter router, VenueCatalog catalog,
                                 ChildOrderTracker tracker, OrderDeskProperties properties,
                                 ObjectProvider<FixVenueClient> venueClient) {
        this.orderService = orderService;
        this.router = router;
        this.catalog = catalog;
        this.tracker = tracker;
        this.properties = properties;
        this.venueClient = venueClient;
    }

    public void handle(ExecutionReport report, String actor) {
        if (report.execType() == com.orderdesk.core.domain.ExecType.REJECTED) {
            handleReject(report, actor);
            return;
        }
        Order persisted = orderService.applyExecutionReport(report, actor);
        if (persisted == null) {
            return;
        }
        if (report.execType() == com.orderdesk.core.domain.ExecType.PARTIAL_FILL
                || report.execType() == com.orderdesk.core.domain.ExecType.FILL) {
            tracker.fill(report.orderId(), report.venue(), report.lastQty());
        }
        if (persisted.state().isTerminal()) {
            tracker.clear(persisted.id());
        }
    }

    private void handleReject(ExecutionReport report, String actor) {
        BigDecimal rejectedRemainder = tracker.markRejected(report.orderId(), report.venue());
        Order order;
        try {
            order = orderService.get(report.orderId());
        } catch (RuntimeException e) {
            log.warn("venue reject for unknown order {}", report.orderId());
            return;
        }
        if (rejectedRemainder.signum() > 0) {
            List<ChildOrderSlice> reroutes = router.reroute(order, rejectedRemainder, order.limitPrice(),
                    catalog.snapshots(), tracker.excludedFor(order.id()),
                    properties.getRouter().getMaxChildOrders());
            if (!reroutes.isEmpty()) {
                FixVenueClient client = venueClient.getObject();
                for (ChildOrderSlice slice : reroutes) {
                    String childId = client.nextChildId(order.id(), slice.venueId());
                    boolean sent = client.sendNew(slice.venueId(), order, childId, order.limitPrice(), slice.qty());
                    if (sent) {
                        tracker.add(order.id(), slice.venueId(), slice.qty());
                    }
                }
                log.warn("venue {} rejected {} of order {}; re-routed remainder across {}",
                        report.venue(), rejectedRemainder, order.clientOrderId(),
                        reroutes.stream().map(ChildOrderSlice::venueId).toList());
                return;
            }
        }

        boolean nothingElseWorking = tracker.totalRemaining(order.id()).signum() == 0;
        if (order.state() == OrderState.PENDING_NEW && order.cumQty().signum() == 0 && nothingElseWorking) {
            orderService.applyExecutionReport(report, actor);
        } else {
            log.warn("venue reject on {} absorbed; order {} has other live slices", report.venue(),
                    order.clientOrderId());
        }
    }
}
