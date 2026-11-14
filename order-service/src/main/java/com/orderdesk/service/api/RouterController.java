package com.orderdesk.service.api;

import java.util.LinkedHashMap;
import java.util.Map;

import com.orderdesk.service.routing.ConfigurableSmartOrderRouter;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/router")
public class RouterController {

    private final ConfigurableSmartOrderRouter router;

    public RouterController(ConfigurableSmartOrderRouter router) {
        this.router = router;
    }

    @GetMapping
    public Map<String, Object> state() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("strategy", router.current());
        body.put("available", router.available());
        return body;
    }

    @PostMapping("/strategy")
    public Map<String, Object> select(@RequestBody Map<String, String> body) {
        String strategy = body.get("strategy");
        if (strategy == null || strategy.isBlank()) {
            throw new IllegalArgumentException("strategy is required");
        }
        return Map.of("strategy", router.select(strategy));
    }
}
