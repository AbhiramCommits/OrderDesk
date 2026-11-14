package com.orderdesk.service.api.dto;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.orderdesk.core.domain.ExecutionReport;
import com.orderdesk.core.domain.Order;
import com.orderdesk.service.persistence.AuditRepository;
import com.orderdesk.service.persistence.PositionRepository;

/** API records shared by the REST controllers and the React client. */
public final class ApiDtos {

    private ApiDtos() {
    }

    public record OrderView(UUID id, String clientOrderId, String origClientOrderId, String account,
                            String symbol, String side, String orderType, String timeInForce, BigDecimal qty,
                            BigDecimal limitPrice, BigDecimal leavesQty, BigDecimal cumQty, BigDecimal avgPx,
                            String state, String rejectReason, String venue, Instant createdAt, Instant updatedAt,
                            long version) {
        public static OrderView from(Order order) {
            return new OrderView(order.id(), order.clientOrderId(), order.origClientOrderId(), order.account(),
                    order.symbol(), order.side().name(), order.orderType().name(), order.timeInForce().name(),
                    order.qty(), order.limitPrice(), order.leavesQty(), order.cumQty(), order.avgPx(),
                    order.state().name(), order.rejectReason(), order.venue(), order.createdAt(),
                    order.updatedAt(), order.version());
        }
    }

    public record ExecutionView(UUID id, String execId, String venue, String execType, BigDecimal lastQty,
                                BigDecimal lastPx, Instant transactTime, String rawFix) {
        public static ExecutionView from(ExecutionReport report) {
            return new ExecutionView(report.orderId(), report.execId(), report.venue(),
                    report.execType().name(), report.lastQty(), report.lastPx(), report.transactTime(),
                    report.rawFix());
        }
    }

    public record AuditView(long id, Instant at, String actor, String action, String fromState,
                            String toState, Map<String, Object> detail) {
        public static AuditView from(AuditRepository.AuditEntry entry) {
            return new AuditView(entry.id(), entry.at(), entry.actor(), entry.action(), entry.fromState(),
                    entry.toState(), entry.detail());
        }
    }

    public record OrderDetailView(OrderView order, List<ExecutionView> executions, List<AuditView> audit) {
    }

    public record NewOrderBody(String clientOrderId, String account, String symbol, String side,
                               String orderType, String timeInForce, BigDecimal qty, BigDecimal limitPrice,
                               String actor) {
    }

    public record CancelBody(String actor, String reason) {
    }

    public record AmendBody(BigDecimal qty, BigDecimal limitPrice, String actor) {
    }

    public record PositionView(String account, String symbol, BigDecimal netQty, BigDecimal avgPx,
                               BigDecimal realizedPnl, BigDecimal markPrice, BigDecimal unrealizedPnl) {
        public static PositionView from(PositionRepository.PositionRow row, BigDecimal markPrice,
                                        BigDecimal unrealizedPnl) {
            return new PositionView(row.account(), row.symbol(), row.netQty(), row.avgPx(),
                    row.realizedPnl(), markPrice, unrealizedPnl);
        }
    }

    public record RiskLimitView(long id, String account, String symbol, BigDecimal maxOrderNotional,
                                BigDecimal maxPositionQty, BigDecimal maxOrderQty, BigDecimal fatFingerBps,
                                boolean enabled) {
    }

    public record KillSwitchBody(String scope, String account, Boolean enabled, String actor) {
    }

    public record VenueView(String id, boolean sessionUp, String quote, long latencyMicros,
                            String rejectRate, String capacity, long sent, long rejected) {
    }

    public record ErrorView(String error, String reason, Map<String, Object> details) {
    }
}
