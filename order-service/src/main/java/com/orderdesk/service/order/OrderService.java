package com.orderdesk.service.order;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.orderdesk.core.domain.ExecType;
import com.orderdesk.core.domain.ExecutionReport;
import com.orderdesk.core.domain.Order;
import com.orderdesk.core.domain.OrderEvent;
import com.orderdesk.core.domain.OrderRequest;
import com.orderdesk.core.domain.OrderState;
import com.orderdesk.core.domain.TransitionResult;
import com.orderdesk.core.risk.RiskEngine;
import com.orderdesk.core.statemachine.OrderStateMachine;
import com.orderdesk.service.persistence.AuditRepository;
import com.orderdesk.service.persistence.ExecutionRepository;
import com.orderdesk.service.persistence.IdempotencyGuard;
import com.orderdesk.service.persistence.OrderRepository;
import com.orderdesk.service.position.PositionService;
import com.orderdesk.service.risk.RiskService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Owns every order-state transition. Each command runs in one transaction that
 * updates the order (optimistic version guard), appends an audit row and
 * publishes a change event. Inbound FIX replay is a no-op via
 * {@link IdempotencyGuard} and the unique client order id.
 */
@Service
public class OrderService {

    private static final Logger log = LoggerFactory.getLogger(OrderService.class);

    private final OrderRepository orders;
    private final ExecutionRepository executions;
    private final AuditRepository audit;
    private final IdempotencyGuard idempotency;
    private final OrderStateMachine stateMachine;
    private final PositionService positions;
    private final WorkingOrderIndex index;
    private final OrderDispatcher dispatcher;
    private final ApplicationEventPublisher events;
    private final RiskService riskService;
    private final MeterRegistry meterRegistry;

    public OrderService(OrderRepository orders, ExecutionRepository executions, AuditRepository audit,
                        IdempotencyGuard idempotency, OrderStateMachine stateMachine, PositionService positions,
                        WorkingOrderIndex index, OrderDispatcher dispatcher, ApplicationEventPublisher events,
                        RiskService riskService, MeterRegistry meterRegistry) {
        this.orders = orders;
        this.executions = executions;
        this.audit = audit;
        this.idempotency = idempotency;
        this.stateMachine = stateMachine;
        this.positions = positions;
        this.index = index;
        this.dispatcher = dispatcher;
        this.events = events;
        this.riskService = riskService;
        this.meterRegistry = meterRegistry;
    }

    @Transactional
    public Order handleNew(OrderRequest request, FixSessionContext fix, String actor) {
        Optional<Order> existingByClientId = orders.findByClientOrderId(request.clientOrderId());
        if (existingByClientId.isPresent()) {
            log.info("duplicate client_order_id {} - returning existing order {} (no-op)",
                    request.clientOrderId(), existingByClientId.get().id());
            if (fix != null) {
                idempotency.markProcessed(fix.sessionId(), fix.msgSeqNum(), request.clientOrderId());
            }
            return existingByClientId.get();
        }
        if (fix != null && !idempotency.markProcessed(fix.sessionId(), fix.msgSeqNum(), request.clientOrderId())) {
            Order existing = orders.findByClientOrderId(request.clientOrderId())
                    .orElseThrow(() -> new OrderNotFoundException(request.clientOrderId()));
            log.info("duplicate FIX message {}:{} - returning existing order {} (no-op)",
                    fix.sessionId(), fix.msgSeqNum(), existing.id());
            return existing;
        }

        Instant now = Instant.now();
        Order order = Order.newOrder(request, now);
        if (!orders.insertIfAbsent(order)) {
            return orders.findByClientOrderId(request.clientOrderId())
                    .orElseThrow(() -> new OrderNotFoundException(request.clientOrderId()));
        }
        index.put(order);
        Map<String, Object> createDetail = new LinkedHashMap<>();
        createDetail.put("symbol", order.symbol());
        createDetail.put("side", order.side().name());
        createDetail.put("qty", order.qty());
        createDetail.put("orderType", order.orderType().name());
        createDetail.put("limitPrice", order.limitPrice());
        audit.append(order.id(), actor, "NEW", null, OrderState.NEW.name(), createDetail);

        RiskEngine.RiskDecision risk = riskService.evaluate(request);
        if (!risk.accepted()) {
            TransitionResult rejected = stateMachine.apply(order, OrderEvent.reject(risk.rejectText(), null));
            if (!rejected.applied()) {
                throw new OrderRejectedException(rejected.reason());
            }
            Order persistedReject = persistTransition(order, rejected.order(), actor, "RISK_REJECT",
                    Map.of("reason", risk.reject().reason().name(), "text", risk.rejectText(),
                            "check", risk.failedCheck() == null ? "unknown" : risk.failedCheck()));
            events.publishEvent(OrderChangedEvent.riskReject(persistedReject, risk.rejectText()));
            return persistedReject;
        }

        TransitionResult submitted = stateMachine.apply(order, OrderEvent.submit());
        if (!submitted.applied()) {
            throw new OrderRejectedException(submitted.reason());
        }
        Order persisted = persistTransition(order, submitted.order(), actor, "SUBMIT",
                Map.of("actor", actor));
        events.publishEvent(OrderChangedEvent.order(persisted));

        try {
            dispatcher.dispatch(persisted, request.limitPrice());
        } catch (RuntimeException e) {
            // The order stays PENDING_NEW; RecoveryService will re-query it.
            log.warn("dispatch failed for order {}: {}", persisted.id(), e.getMessage());
        }
        return persisted;
    }

    public Order handleNew(OrderRequest request, String actor) {
        return handleNew(request, null, actor);
    }

    @Transactional
    public Order handleCancel(UUID orderId, String actor) {
        Order current = lockOrder(orderId);
        if (current.state() == OrderState.PENDING_CANCEL) {
            return current;
        }
        TransitionResult result = stateMachine.apply(current, OrderEvent.cancelRequest());
        if (!result.applied()) {
            throw new OrderRejectedException(result.reason());
        }
        Order persisted = persistTransition(current, result.order(), actor, "CANCEL_REQUEST",
                Map.of("reason", "user requested cancel"));
        events.publishEvent(OrderChangedEvent.order(persisted));
        try {
            dispatcher.cancel(persisted);
        } catch (RuntimeException e) {
            log.warn("cancel dispatch failed for order {}: {}", persisted.id(), e.getMessage());
        }
        return persisted;
    }

    @Transactional
    public Order handleCancelByClientOrderId(String clientOrderId, String actor) {
        Order current = orders.findByClientOrderId(clientOrderId)
                .orElseThrow(() -> new OrderNotFoundException(clientOrderId));
        return doCancel(current, actor);
    }

    private Order doCancel(Order current, String actor) {
        if (current.state() == OrderState.PENDING_CANCEL) {
            return current;
        }
        TransitionResult result = stateMachine.apply(current, OrderEvent.cancelRequest());
        if (!result.applied()) {
            throw new OrderRejectedException(result.reason());
        }
        Order persisted = persistTransition(current, result.order(), actor, "CANCEL_REQUEST",
                Map.of("reason", "cancel requested"));
        events.publishEvent(OrderChangedEvent.order(persisted));
        dispatcher.cancel(persisted);
        return persisted;
    }

    @Transactional
    public Order handleReplace(UUID orderId, BigDecimal newQty, BigDecimal newLimitPrice, String actor) {
        Order current = lockOrder(orderId);
        return doReplace(current, newQty, newLimitPrice, actor);
    }

    @Transactional
    public Order handleReplaceByClientOrderId(String clientOrderId, BigDecimal newQty, BigDecimal newLimitPrice,
                                              String actor) {
        Order current = orders.findByClientOrderId(clientOrderId)
                .orElseThrow(() -> new OrderNotFoundException(clientOrderId));
        return doReplace(current, newQty, newLimitPrice, actor);
    }

    private Order doReplace(Order current, BigDecimal newQty, BigDecimal newLimitPrice, String actor) {
        BigDecimal qty = newQty == null ? current.qty() : newQty;
        BigDecimal px = newLimitPrice == null ? current.limitPrice() : newLimitPrice;
        OrderRequest amended = new OrderRequest(current.clientOrderId(), current.account(), current.symbol(),
                current.side(), current.orderType(), current.timeInForce(), qty, px);
        RiskEngine.RiskDecision risk = riskService.evaluate(amended);
        if (!risk.accepted()) {
            audit.append(current.id(), actor, "AMEND_REJECT", current.state().name(), current.state().name(),
                    Map.of("reason", risk.reject().reason().name(), "text", risk.rejectText()));
            throw new OrderRejectedException(risk.rejectText());
        }
        TransitionResult result = stateMachine.apply(current, OrderEvent.replaceRequest(qty, px));
        if (!result.applied()) {
            throw new OrderRejectedException(result.reason());
        }
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("newQty", qty);
        detail.put("newLimitPrice", px);
        Order persisted = persistTransition(current, result.order(), actor, "REPLACE_REQUEST", detail);
        events.publishEvent(OrderChangedEvent.order(persisted));
        try {
            dispatcher.replace(persisted, qty, px);
        } catch (RuntimeException e) {
            log.warn("replace dispatch failed for order {}: {}", persisted.id(), e.getMessage());
        }
        return persisted;
    }

    /**
     * Applies a venue or gateway execution report. Duplicate exec ids are
     * no-ops; position updates commit in the same transaction as the fill.
     */
    @Transactional
    public Order applyExecutionReport(ExecutionReport report, String actor) {
        Optional<Order> maybeOrder = orders.findByIdForUpdate(report.orderId());
        if (maybeOrder.isEmpty()) {
            log.warn("execution report for unknown order {} ignored (execId={})",
                    report.orderId(), report.execId());
            return null;
        }
        Order current = maybeOrder.get();
        if (executions.existsByExecId(report.execId())) {
            log.info("duplicate exec id {} - no-op", report.execId());
            return current;
        }

        OrderEvent event = toEvent(current, report);
        TransitionResult result = stateMachine.apply(current, event);
        if (!result.applied()) {
            log.warn("execution {} not applied to {}: {}", report.execId(), current.state(), result.reason());
            audit.append(current.id(), actor, "EXEC_IGNORED", current.state().name(), current.state().name(),
                    Map.of("execId", report.execId(), "execType", report.execType().name(),
                            "reason", result.reason() == null ? "n/a" : result.reason()));
            executions.insert(report);
            return current;
        }

        Order next = result.order();
        Order persisted = save(next, current.version());
        audit.append(persisted.id(), actor, report.execType().name(), current.state().name(),
                persisted.state().name(), execDetail(report));
        executions.insert(report);
        Counter.builder("orderdesk.executions")
                .tag("venue", report.venue() == null ? "LOCAL" : report.venue())
                .tag("execType", report.execType().name())
                .register(meterRegistry)
                .increment();
        if (report.execType() == ExecType.PARTIAL_FILL || report.execType() == ExecType.FILL) {
            positions.applyExecution(persisted, report.lastQty(), report.lastPx());
        }
        events.publishEvent(OrderChangedEvent.execution(persisted, report.execType()));
        return persisted;
    }

    @Transactional(readOnly = true)
    public Order get(UUID id) {
        return orders.findById(id).orElseThrow(() -> new OrderNotFoundException(id));
    }

    private Order lockOrder(UUID id) {
        return orders.findByIdForUpdate(id).orElseThrow(() -> new OrderNotFoundException(id));
    }

    private Order persistTransition(Order current, Order next, String actor, String action,
                                    Map<String, Object> detail) {
        Order persisted = save(next, current.version());
        audit.append(persisted.id(), actor, action, current.state().name(), persisted.state().name(), detail);
        index.put(persisted);
        return persisted;
    }

    private Order save(Order next, long expectedVersion) {
        int updated = orders.update(next, expectedVersion);
        if (updated == 0) {
            throw new OptimisticLockingFailureException(
                    "order " + next.id() + " was modified concurrently (expected version " + expectedVersion + ")");
        }
        Order persisted = next.withVersion(expectedVersion + 1);
        index.put(persisted);
        return persisted;
    }

    private OrderEvent toEvent(Order current, ExecutionReport report) {
        return switch (report.execType()) {
            case NEW -> OrderEvent.ack(report.venue());
            case PARTIAL_FILL -> OrderEvent.partialFill(report.lastQty(), report.lastPx(), report.venue());
            case FILL -> OrderEvent.fill(report.lastQty(), report.lastPx(), report.venue());
            case CANCELED -> OrderEvent.cancelAck(report.venue());
            case EXPIRED -> OrderEvent.expire(report.text() == null ? "expired" : report.text());
            case CANCEL_REJECTED -> OrderEvent.cancelReject(report.text(), report.venue());
            case REPLACED -> OrderEvent.replaceAck(report.lastQty(), report.lastPx(), report.venue());
            case REPLACE_REJECTED -> OrderEvent.replaceReject(report.text(), report.venue());
            case REJECTED -> current.state() == OrderState.PENDING_CANCEL
                    ? OrderEvent.cancelReject(report.text(), report.venue())
                    : current.state() == OrderState.PENDING_REPLACE
                    ? OrderEvent.replaceReject(report.text(), report.venue())
                    : OrderEvent.reject(report.text(), report.venue());
        };
    }

    private Map<String, Object> execDetail(ExecutionReport report) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("execId", report.execId());
        detail.put("execType", report.execType().name());
        detail.put("venue", report.venue());
        detail.put("lastQty", report.lastQty());
        detail.put("lastPx", report.lastPx());
        if (report.text() != null) {
            detail.put("text", report.text());
        }
        return detail;
    }
}
