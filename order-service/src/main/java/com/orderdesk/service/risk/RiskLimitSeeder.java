package com.orderdesk.service.risk;

import java.math.BigDecimal;

import com.orderdesk.service.persistence.RiskLimitRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/** Seeds demo risk limits the first time the service runs against an empty database. */
@Component
public class RiskLimitSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(RiskLimitSeeder.class);

    private final RiskLimitRepository repository;

    public RiskLimitSeeder(RiskLimitRepository repository) {
        this.repository = repository;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!repository.findAll().isEmpty()) {
            return;
        }
        repository.insert("ACC-1", null, new BigDecimal("250000"), new BigDecimal("2000"),
                new BigDecimal("1000"), new BigDecimal("300"), true);
        repository.insert("ACC-2", null, new BigDecimal("500000"), new BigDecimal("5000"),
                new BigDecimal("2000"), new BigDecimal("300"), true);
        log.info("seeded default risk limits for ACC-1 and ACC-2");
    }
}
