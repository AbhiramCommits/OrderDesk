package com.orderdesk.service.api;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.orderdesk.service.order.OrderDispatcher;
import com.orderdesk.service.persistence.OrderRepository;
import com.orderdesk.service.risk.RiskRejectRegistry;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Compact metrics view for the blotter health bar and risk panel. */
@RestController
@RequestMapping("/api/metrics")
public class MetricsSummaryController {

    private final MeterRegistry meterRegistry;
    private final RiskRejectRegistry rejects;
    private final OrderRepository orders;
    private final OrderDispatcher dispatcher;

    public MetricsSummaryController(MeterRegistry meterRegistry, RiskRejectRegistry rejects,
                                    OrderRepository orders, OrderDispatcher dispatcher) {
        this.meterRegistry = meterRegistry;
        this.rejects = rejects;
        this.orders = orders;
        this.dispatcher = dispatcher;
    }

    @GetMapping("/summary")
    public Map<String, Object> summary() {
        Map<String, Object> ack = new LinkedHashMap<>();
        List<Timer> timers = meterRegistry.find("orderdesk.ack.latency").timers().stream().toList();
        long count = timers.stream().mapToLong(Timer::count).sum();
        ack.put("count", count);
        ack.put("p50Ms", percentile(timers, 0.5));
        ack.put("p95Ms", percentile(timers, 0.95));
        ack.put("p99Ms", percentile(timers, 0.99));
        ack.put("maxMs", timers.stream().map(t -> t.max(java.util.concurrent.TimeUnit.MILLISECONDS))
                .filter(java.util.Objects::nonNull).mapToDouble(Double::doubleValue).max().orElse(0.0));
        ack.put("meanMs", count == 0 ? 0.0 : timers.stream()
                .mapToDouble(t -> t.mean(java.util.concurrent.TimeUnit.MILLISECONDS) * t.count()).sum() / count);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("time", Instant.now().toString());
        body.put("ackLatency", ack);
        body.put("rejectTotal", rejects.total());
        body.put("rejectsByReason", rejects.snapshot());
        body.put("workingOrders", orders.countNonTerminal());
        body.put("venues", dispatcher.venueStatus().stream()
                .map(v -> Map.of("venue", v.venue(), "sessionUp", v.sessionUp(), "sent", v.sent(),
                        "rejected", v.rejected()))
                .toList());
        body.put("executions", meterRegistry.find("orderdesk.executions").counters().stream()
                .mapToDouble(io.micrometer.core.instrument.Counter::count).sum());
        return body;
    }

    private double percentile(List<Timer> timers, double percentile) {
        if (timers.isEmpty()) {
            return 0.0;
        }
        double weighted = 0.0;
        long total = 0;
        for (Timer timer : timers) {
            var snapshot = timer.takeSnapshot();
            var value = snapshot.percentileValues().length == 0 ? 0.0 : 0.0;
            for (var pv : snapshot.percentileValues()) {
                if (Math.abs(pv.percentile() - percentile) < 0.001) {
                    value = pv.value(java.util.concurrent.TimeUnit.MILLISECONDS);
                }
            }
            weighted += value * timer.count();
            total += timer.count();
        }
        return total == 0 ? 0.0 : weighted / total;
    }
}
