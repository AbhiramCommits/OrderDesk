package com.orderdesk.service.position;

import java.math.BigDecimal;

import com.orderdesk.core.domain.Order;
import com.orderdesk.core.position.PositionMath;
import com.orderdesk.service.persistence.PositionRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reconciles every fill into the positions table. Runs inside the order
 * transaction so an execution and its position update commit atomically.
 */
@Service
public class PositionService {

    private final PositionRepository repository;

    public PositionService(PositionRepository repository) {
        this.repository = repository;
    }

    @Transactional
    public PositionRepository.PositionRow applyExecution(Order order, BigDecimal lastQty, BigDecimal lastPx) {
        PositionRepository.PositionRow current = repository.find(order.account(), order.symbol())
                .orElse(new PositionRepository.PositionRow(order.account(), order.symbol(),
                        BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO));
        PositionMath.PositionState before = new PositionMath.PositionState(
                current.netQty(), current.avgPx(), current.realizedPnl());
        PositionMath.PositionState after = PositionMath.apply(before, order.side(), lastQty, lastPx);
        repository.upsert(order.account(), order.symbol(), after.netQty(), after.avgPx(), after.realizedPnl());
        return new PositionRepository.PositionRow(order.account(), order.symbol(), after.netQty(),
                after.avgPx(), after.realizedPnl());
    }

    @Transactional(readOnly = true)
    public PositionRepository.PositionRow get(String account, String symbol) {
        return repository.find(account, symbol).orElse(null);
    }
}
