package com.orderdesk.service.metrics;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import com.orderdesk.core.domain.Order;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

/**
 * Measures order-ack latency from inbound FIX receive to the outbound
 * ExecutionReport send, tagged by venue (GATEWAY when the first report is the
 * gateway ack) and order type. Only the first report per order is recorded.
 */
@Component
public class AckLatencyMetrics {

    private final MeterRegistry registry;
    private final Map<UUID, Long> receivedNanos = new ConcurrentHashMap<>();

    public AckLatencyMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void markReceived(UUID orderId, long nanoTime) {
        receivedNanos.put(orderId, nanoTime);
    }

    public void recordFirstReport(Order order) {
        Long start = receivedNanos.remove(order.id());
        if (start == null) {
            return;
        }
        String venue = order.venue() == null ? "GATEWAY" : order.venue();
        Timer.builder("orderdesk.ack.latency")
                .description("Order ack latency from FIX receive to ExecutionReport send")
                .tag("venue", venue)
                .tag("orderType", order.orderType().name())
                .publishPercentileHistogram()
                .publishPercentiles(0.5, 0.95, 0.99)
                .register(registry)
                .record(System.nanoTime() - start, TimeUnit.NANOSECONDS);
    }
}
