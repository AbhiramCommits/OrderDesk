package com.orderdesk.service.risk;

import java.util.List;
import java.util.Optional;

import com.orderdesk.core.risk.RiskLimit;
import com.orderdesk.service.persistence.RiskLimitRepository;
import org.springframework.stereotype.Service;

@Service
public class RiskLimitService {

    private final RiskLimitRepository repository;

    public RiskLimitService(RiskLimitRepository repository) {
        this.repository = repository;
    }

    /** Symbol-specific row wins; otherwise the account-level row; otherwise defaults. */
    public RiskLimit limitFor(String account, String symbol) {
        return repository.find(account, symbol)
                .map(RiskLimitService::toDomain)
                .orElseGet(() -> RiskLimit.defaults(account, symbol));
    }

    public List<RiskLimit> all() {
        return repository.findAll().stream().map(RiskLimitService::toDomain).toList();
    }

    public Optional<RiskLimit> find(String account, String symbol) {
        return repository.find(account, symbol).map(RiskLimitService::toDomain);
    }

    private static RiskLimit toDomain(RiskLimitRepository.RiskLimitRow row) {
        return new RiskLimit(row.account(), row.symbol(), row.maxOrderNotional(), row.maxPositionQty(),
                row.maxOrderQty(), row.fatFingerBps(), row.enabled());
    }
}
