package com.orderdesk.service.metrics;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import com.orderdesk.service.config.OrderDeskProperties;
import com.orderdesk.service.order.OrderDispatcher;
import com.orderdesk.service.order.WorkingOrderIndex;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.annotation.PostConstruct;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Registers the working-order and per-venue FIX session gauges. */
@Component
public class SessionMetrics {

    private final MeterRegistry registry;
    private final WorkingOrderIndex index;
    private final OrderDispatcher dispatcher;
    private final OrderDeskProperties properties;
    private final Map<String, AtomicInteger> sessionUp = new ConcurrentHashMap<>();

    public SessionMetrics(MeterRegistry registry, WorkingOrderIndex index, OrderDispatcher dispatcher,
                          OrderDeskProperties properties) {
        this.registry = registry;
        this.index = index;
        this.dispatcher = dispatcher;
        this.properties = properties;
    }

    @PostConstruct
    public void register() {
        Gauge.builder("orderdesk.orders.working", index, WorkingOrderIndex::size)
                .description("Orders currently live in the working-order index")
                .register(registry);
        for (OrderDeskProperties.Venue venue : properties.getFix().getVenues()) {
            AtomicInteger up = sessionUp.computeIfAbsent(venue.getId(), key -> {
                AtomicInteger value = new AtomicInteger();
                Gauge.builder("orderdesk.fix.session.up", value, AtomicInteger::get)
                        .description("1 when the FIX session to the venue is logged on")
                        .tag("venue", key)
                        .register(registry);
                return value;
            });
            up.set(0);
        }
    }

    @Scheduled(fixedRate = 5_000)
    public void refresh() {
        for (OrderDispatcher.VenueStatus status : dispatcher.venueStatus()) {
            sessionUp.computeIfAbsent(status.venue(), key -> new AtomicInteger())
                    .set(status.sessionUp() ? 1 : 0);
        }
    }
}
