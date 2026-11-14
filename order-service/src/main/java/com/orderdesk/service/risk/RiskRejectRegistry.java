package com.orderdesk.service.risk;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import com.orderdesk.core.risk.RiskRejectReason;
import org.springframework.stereotype.Component;

/** Live reject counts by reason for the risk panel. */
@Component
public class RiskRejectRegistry {

    private final Map<String, AtomicLong> byReason = new ConcurrentHashMap<>();
    private final AtomicLong total = new AtomicLong();

    public void record(RiskRejectReason reason) {
        byReason.computeIfAbsent(reason.name(), key -> new AtomicLong()).incrementAndGet();
        total.incrementAndGet();
    }

    public Map<String, Long> snapshot() {
        Map<String, Long> result = new LinkedHashMap<>();
        byReason.forEach((reason, count) -> result.put(reason, count.get()));
        return result;
    }

    public long total() {
        return total.get();
    }
}
