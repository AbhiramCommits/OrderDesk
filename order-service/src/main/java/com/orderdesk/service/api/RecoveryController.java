package com.orderdesk.service.api;

import java.util.Map;

import com.orderdesk.service.recovery.RecoveryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/recovery")
public class RecoveryController {

    private final RecoveryService recoveryService;

    public RecoveryController(RecoveryService recoveryService) {
        this.recoveryService = recoveryService;
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        RecoveryService.RecoverySummary summary = recoveryService.lastSummary();
        if (summary == null) {
            return Map.of("recovered", false);
        }
        return Map.of("recovered", true, "ordersLoaded", summary.ordersLoaded(),
                "working", summary.working(), "pending", summary.pending(),
                "pendingRequeries", summary.pendingRequeries(),
                "positionsRestored", summary.positionsRestored(),
                "durationMs", summary.durationMs(), "at", summary.at().toString());
    }
}
