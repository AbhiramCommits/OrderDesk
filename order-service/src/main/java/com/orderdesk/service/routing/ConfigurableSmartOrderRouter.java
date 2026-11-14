package com.orderdesk.service.routing;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.orderdesk.core.domain.Order;
import com.orderdesk.core.routing.BestPriceRouter;
import com.orderdesk.core.routing.ChildOrderSlice;
import com.orderdesk.core.routing.LatencyWeightedSplitRouter;
import com.orderdesk.core.routing.SmartOrderRouter;
import com.orderdesk.core.routing.VenueSnapshot;
import com.orderdesk.service.config.OrderDeskProperties;
import org.springframework.stereotype.Component;

/** Selects and can hot-switch the routing strategy (used by the benchmark comparison). */
@Component
public class ConfigurableSmartOrderRouter implements SmartOrderRouter {

    private final Map<String, SmartOrderRouter> routers = new LinkedHashMap<>();
    private volatile SmartOrderRouter delegate;

    public ConfigurableSmartOrderRouter(OrderDeskProperties properties) {
        routers.put("BEST_PRICE", new BestPriceRouter());
        routers.put("LATENCY_WEIGHTED", new LatencyWeightedSplitRouter());
        String configured = properties.getRouter().getStrategy().toUpperCase(Locale.ROOT);
        this.delegate = routers.getOrDefault(configured, routers.get("BEST_PRICE"));
    }

    public synchronized String select(String strategy) {
        SmartOrderRouter selected = routers.get(strategy.toUpperCase(Locale.ROOT));
        if (selected == null) {
            throw new IllegalArgumentException("unknown strategy " + strategy + "; available " + routers.keySet());
        }
        delegate = selected;
        return delegate.name();
    }

    public String current() {
        return delegate.name();
    }

    public Set<String> available() {
        return routers.keySet();
    }

    @Override
    public String name() {
        return delegate.name();
    }

    @Override
    public List<ChildOrderSlice> route(Order order, BigDecimal quantity, BigDecimal limitPrice,
                                       List<VenueSnapshot> venues, int maxChildOrders) {
        return delegate.route(order, quantity, limitPrice, venues, maxChildOrders);
    }

    @Override
    public List<ChildOrderSlice> reroute(Order order, BigDecimal quantity, BigDecimal limitPrice,
                                         List<VenueSnapshot> venues, Set<String> excludedVenues,
                                         int maxChildOrders) {
        return delegate.reroute(order, quantity, limitPrice, venues, excludedVenues, maxChildOrders);
    }
}
