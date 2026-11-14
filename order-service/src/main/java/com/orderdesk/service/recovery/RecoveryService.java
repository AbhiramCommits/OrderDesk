package com.orderdesk.service.recovery;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import com.orderdesk.core.domain.Order;
import com.orderdesk.core.domain.OrderState;
import com.orderdesk.service.order.WorkingOrderIndex;
import com.orderdesk.service.persistence.AuditRepository;
import com.orderdesk.service.persistence.OrderRepository;
import com.orderdesk.service.persistence.PositionRepository;
import org.slf4j.Logger;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Rebuilds the in-memory working-order index from Postgres at startup and flags
 * in-flight PENDING_* orders that are older than the configured timeout so they
 * can be re-queried with the venue instead of being lost.
 */
@Component
public class RecoveryService implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(RecoveryService.class);

    private final OrderRepository orders;
    private final PositionRepository positions;
    private final AuditRepository audit;
    private final WorkingOrderIndex index;
    private final Duration pendingTimeout;
    private final Counter restoredCounter;
    private volatile RecoverySummary lastSummary;
    private volatile long lastDurationMs;
    private volatile Instant lastRecoveryAt;

    public RecoveryService(OrderRepository orders, PositionRepository positions, AuditRepository audit,
                           WorkingOrderIndex index, MeterRegistry meterRegistry,
                           @Value("${orderdesk.recovery.pending-timeout-seconds:60}") long pendingTimeoutSeconds) {
        this.orders = orders;
        this.positions = positions;
        this.audit = audit;
        this.index = index;
        this.pendingTimeout = Duration.ofSeconds(pendingTimeoutSeconds);
        this.restoredCounter = Counter.builder("orderdesk.recovery.orders.restored")
                .description("Orders restored into the working index at startup")
                .register(meterRegistry);
    }

    @Override
    public void run(ApplicationArguments args) {
        recover();
    }

    /** Public so tests can simulate a restart without recreating the JVM. */
    public RecoverySummary recover() {
        long start = System.nanoTime();
        index.clear();
        List<Order> live = orders.listNonTerminal();
        Instant threshold = Instant.now().minus(pendingTimeout);
        int pending = 0;
        int working = 0;
        int requery = 0;
        int restored = 0;
        for (Order order : live) {
            index.put(order);
            restored++;
            restoredCounter.increment();
            if (order.state().isPending()) {
                pending++;
                if (order.updatedAt().isBefore(threshold)) {
                    requery++;
                    audit.append(order.id(), "SYSTEM", "RECOVERY_REQUERY", order.state().name(),
                            order.state().name(),
                            java.util.Map.of("reason", "pending beyond timeout", "timeoutSeconds",
                                    pendingTimeout.toSeconds()));
                    log.warn("order {} is {} since {} - flagged for venue re-query",
                            order.clientOrderId(), order.state(), order.updatedAt());
                }
            } else {
                working++;
            }
        }
        index.markLoaded(restored);
        long positionCount = positions.count();
        lastDurationMs = (System.nanoTime() - start) / 1_000_000;
        lastRecoveryAt = Instant.now();
        log.info("Recovery summary: ordersLoaded={} working={} pending={} pendingRequeries={} positionsRestored={}",
                restored, working, pending, requery, positionCount);
        RecoverySummary summary = new RecoverySummary(restored, working, pending, requery, positionCount,
                lastDurationMs, lastRecoveryAt);
        lastSummary = summary;
        return summary;
    }

    public RecoverySummary lastSummary() {
        return lastSummary;
    }

    public record RecoverySummary(int ordersLoaded, int working, int pending, int pendingRequeries,
                                  long positionsRestored, long durationMs, Instant at) {
    }
}
