package com.orderdesk.service.order;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicLong;

import com.orderdesk.core.domain.Order;
import org.springframework.stereotype.Component;

/**
 * In-memory index of live orders. It is a cache only: Postgres remains the
 * source of truth and {@link RecoveryService} rebuilds the index on startup.
 */
@Component
public class WorkingOrderIndex {

    private final ConcurrentMap<UUID, Order> working = new ConcurrentHashMap<>();
    private final AtomicLong loaded = new AtomicLong();

    public void put(Order order) {
        if (order.state().isTerminal()) {
            working.remove(order.id());
        } else {
            working.put(order.id(), order);
        }
    }

    public void remove(UUID id) {
        working.remove(id);
    }

    public Optional<Order> get(UUID id) {
        return Optional.ofNullable(working.get(id));
    }

    public int size() {
        return working.size();
    }

    public void clear() {
        working.clear();
    }

    public void markLoaded(long count) {
        loaded.set(count);
    }

    public long loaded() {
        return loaded.get();
    }
}
