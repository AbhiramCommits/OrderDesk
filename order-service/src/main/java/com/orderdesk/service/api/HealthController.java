package com.orderdesk.service.api;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.boot.info.BuildProperties;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Liveness/readiness surface for the blotter's HealthBar and for humans.
 * Reports build metadata and live database connectivity.
 */
@RestController
@RequestMapping("/api")
public class HealthController {

    private final JdbcTemplate jdbcTemplate;
    private final BuildProperties buildProperties;

    public HealthController(JdbcTemplate jdbcTemplate, BuildProperties buildProperties) {
        this.jdbcTemplate = jdbcTemplate;
        this.buildProperties = buildProperties;
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        Map<String, Object> db = new LinkedHashMap<>();
        long start = System.nanoTime();
        try {
            Integer one = jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            db.put("status", one != null && one == 1 ? "UP" : "DOWN");
            db.put("database", jdbcTemplate.queryForObject("SELECT current_database()", String.class));
            db.put("latencyMs", (System.nanoTime() - start) / 1_000_000.0);
        } catch (Exception e) {
            db.put("status", "DOWN");
            db.put("error", e.getMessage());
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("service", "orderdesk");
        body.put("version", buildProperties.getVersion());
        body.put("buildTime", buildProperties.getTime() == null ? null : buildProperties.getTime().toString());
        body.put("status", "UP".equals(db.get("status")) ? "UP" : "DEGRADED");
        body.put("time", Instant.now().toString());
        body.put("database", db);
        return body;
    }
}
