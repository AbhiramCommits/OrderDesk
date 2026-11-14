package com.orderdesk.service.fix;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;

import com.orderdesk.core.domain.Order;
import com.orderdesk.core.domain.Side;
import com.orderdesk.service.config.OrderDeskProperties;
import com.orderdesk.service.order.OrderDispatcher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * FIX-backed order dispatcher. Step 3 routes each order to the venue with the
 * best quoted price; step 4 replaces this with capacity-aware child slicing.
 */
@Component
@ConditionalOnProperty(name = "orderdesk.fix.enabled", havingValue = "true", matchIfMissing = true)
public class FixOrderDispatcher implements OrderDispatcher {

    private static final Logger log = LoggerFactory.getLogger(FixOrderDispatcher.class);

    private final FixVenueClient client;
    private final OrderDeskProperties properties;

    public FixOrderDispatcher(FixVenueClient client, OrderDeskProperties properties) {
        this.client = client;
        this.properties = properties;
    }

    @Override
    public void dispatch(Order order, BigDecimal limitPrice) {
        OrderDeskProperties.Venue venue = bestVenue(order.side());
        if (venue == null) {
            log.warn("no venue configured for order {}", order.clientOrderId());
            return;
        }
        String childId = client.nextChildId(order.id(), venue.getId());
        client.sendNew(venue.getId(), order, childId, limitPrice);
        log.info("routed order {} to {} as child {}", order.clientOrderId(), venue.getId(), childId);
    }

    private OrderDeskProperties.Venue bestVenue(Side side) {
        List<OrderDeskProperties.Venue> venues = properties.getFix().getVenues();
        if (venues.isEmpty()) {
            return null;
        }
        Comparator<OrderDeskProperties.Venue> byPrice = Comparator.comparing(OrderDeskProperties.Venue::getBasePrice);
        return side == Side.BUY ? venues.stream().min(byPrice).orElse(null)
                : venues.stream().max(byPrice).orElse(null);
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
