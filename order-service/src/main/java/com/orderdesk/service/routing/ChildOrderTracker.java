package com.orderdesk.service.routing;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import org.springframework.stereotype.Component;

/**
 * Tracks the live quantity of each parent order's child slices per venue so a
 * venue reject can be re-routed with exactly the unfilled remainder.
 */
@Component
public class ChildOrderTracker {

    public record SliceKey(UUID orderId, String venue) {
    }

    private static final class SliceState {
        BigDecimal qty = BigDecimal.ZERO;
        BigDecimal filled = BigDecimal.ZERO;
        boolean rejected;

        BigDecimal remaining() {
            return rejected ? BigDecimal.ZERO : qty.subtract(filled).max(BigDecimal.ZERO);
        }
    }

    private final ConcurrentMap<SliceKey, SliceState> slices = new ConcurrentHashMap<>();
    private final ConcurrentMap<UUID, Set<String>> excluded = new ConcurrentHashMap<>();

    public synchronized void add(UUID orderId, String venue, BigDecimal qty) {
        SliceState state = slices.computeIfAbsent(new SliceKey(orderId, venue), key -> new SliceState());
        state.qty = state.qty.add(qty);
        state.rejected = false;
    }

    public synchronized void fill(UUID orderId, String venue, BigDecimal qty) {
        SliceState state = slices.get(new SliceKey(orderId, venue));
        if (state != null) {
            state.filled = state.filled.add(qty).min(state.qty);
        }
    }

    /** Marks a venue slice failed and returns its unfilled quantity for re-routing. */
    public synchronized BigDecimal markRejected(UUID orderId, String venue) {
        SliceState state = slices.get(new SliceKey(orderId, venue));
        BigDecimal remaining = state == null ? BigDecimal.ZERO : state.remaining();
        if (state != null) {
            state.rejected = true;
        }
        excluded.computeIfAbsent(orderId, key -> ConcurrentHashMap.newKeySet()).add(venue);
        return remaining;
    }

    public Set<String> excludedFor(UUID orderId) {
        return Set.copyOf(excluded.getOrDefault(orderId, Set.of()));
    }

    public BigDecimal remainingForVenue(UUID orderId, String venue) {
        SliceState state = slices.get(new SliceKey(orderId, venue));
        return state == null ? BigDecimal.ZERO : state.remaining();
    }

    public BigDecimal totalRemaining(UUID orderId) {
        return slices.entrySet().stream()
                .filter(entry -> entry.getKey().orderId().equals(orderId))
                .map(entry -> entry.getValue().remaining())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public Map<String, BigDecimal> remainingByVenue(UUID orderId) {
        Map<String, BigDecimal> result = new java.util.LinkedHashMap<>();
        slices.forEach((key, value) -> {
            if (key.orderId().equals(orderId) && value.remaining().signum() > 0) {
                result.merge(key.venue(), value.remaining(), BigDecimal::add);
            }
        });
        return result;
    }

    public synchronized void clear(UUID orderId) {
        slices.keySet().removeIf(key -> key.orderId().equals(orderId));
        excluded.remove(orderId);
    }
}
