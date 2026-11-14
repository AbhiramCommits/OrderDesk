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
        ensure("ACC-1", new BigDecimal("250000"), new BigDecimal("2000"), new BigDecimal("1000"),
                new BigDecimal("300"));
        ensure("ACC-2", new BigDecimal("500000"), new BigDecimal("5000"), new BigDecimal("2000"),
                new BigDecimal("300"));
        ensure("BENCH", new BigDecimal("1000000000000"), new BigDecimal("1000000000"),
                new BigDecimal("1000000"), new BigDecimal("500"));
        log.info("default risk limits present for ACC-1, ACC-2 and BENCH");
    }

    private void ensure(String account, BigDecimal notional, BigDecimal position, BigDecimal qty,
                        BigDecimal fatFinger) {
        if (repository.find(account, null).isPresent()) {
            return;
        }
        repository.insert(account, null, notional, position, qty, fatFinger, true);
    }
}
