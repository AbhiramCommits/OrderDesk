package com.orderdesk.service.fix;

import java.time.LocalDateTime;
import java.util.UUID;

import com.orderdesk.core.domain.ExecType;
import com.orderdesk.core.domain.Order;
import com.orderdesk.core.domain.OrderState;
import com.orderdesk.service.metrics.AckLatencyMetrics;
import com.orderdesk.service.order.OrderChangedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import quickfix.Session;
import quickfix.SessionID;
import quickfix.field.Account;
import quickfix.field.AvgPx;
import quickfix.field.ClOrdID;
import quickfix.field.CumQty;
import quickfix.field.ExecID;
import quickfix.field.LastPx;
import quickfix.field.LastQty;
import quickfix.field.LeavesQty;
import quickfix.field.OrdStatus;
import quickfix.field.OrderID;
import quickfix.field.OrderQty;
import quickfix.field.OrigClOrdID;
import quickfix.field.Price;
import quickfix.field.Symbol;
import quickfix.field.Text;
import quickfix.field.TransactTime;
import quickfix.fix44.ExecutionReport;
import quickfix.fix44.OrderCancelReject;

/**
 * Sends ExecutionReport(8) and OrderCancelReject(9) back to the client FIX
 * session that owns an order, so the demo client sees the full lifecycle.
 */
@Component
public class FixOutboundNotifier {

    private static final Logger log = LoggerFactory.getLogger(FixOutboundNotifier.class);

    private final ClientSessionRegistry registry;
    private final AckLatencyMetrics ackLatency;

    public FixOutboundNotifier(ClientSessionRegistry registry, AckLatencyMetrics ackLatency) {
        this.registry = registry;
        this.ackLatency = ackLatency;
    }

    @EventListener
    public void onOrderChanged(OrderChangedEvent event) {
        if (event.order() == null) {
            return;
        }
        registry.find(event.order().id()).ifPresent(sessionId -> {
            send(event.order(), sessionId, event.execType());
            if (event.order().state().isTerminal()) {
                registry.unbind(event.order().id());
            }
        });
    }

    public void send(Order order, SessionID sessionId) {
        send(order, sessionId, null);
    }

    public void send(Order order, SessionID sessionId, ExecType hint) {
        if (hint == ExecType.CANCEL_REJECTED || hint == ExecType.REPLACE_REJECTED) {
            sendCancelReject(sessionId, order.origClientOrderId() == null
                    ? order.clientOrderId() : order.origClientOrderId(), order.clientOrderId(),
                    order.rejectReason() == null ? "venue rejected amend/cancel" : order.rejectReason());
            return;
        }
        try {
            ExecType execType = hint != null ? hint : execTypeFor(order.state());
            char execTypeChar = fixExecType(execType, order.state());
            char ordStatus = fixOrdStatus(order.state());
            ExecutionReport report = new ExecutionReport(
                    new OrderID(order.id().toString()),
                    new ExecID("GW-" + order.id() + "-" + execTypeChar + "-" + System.nanoTime()),
                    new quickfix.field.ExecType(execTypeChar),
                    new OrdStatus(ordStatus),
                    new quickfix.field.Side(FixMessageMapper.toFixSide(order.side())),
                    new LeavesQty(order.leavesQty().doubleValue()),
                    new CumQty(order.cumQty().doubleValue()),
                    new AvgPx(order.avgPx().doubleValue()));
            report.set(new ClOrdID(order.clientOrderId()));
            report.set(new Symbol(order.symbol()));
            report.set(new OrderQty(order.qty().doubleValue()));
            report.set(new Account(order.account()));
            report.set(new TransactTime(LocalDateTime.now()));
            if (order.limitPrice() != null) {
                report.set(new Price(order.limitPrice().doubleValue()));
            }
            if (order.rejectReason() != null) {
                report.set(new Text(order.rejectReason()));
            }
            boolean sent = Session.sendToTarget(report, sessionId);
            ackLatency.recordFirstReport(order);
            log.info("FIX out -> {} order={} state={} execType={} sent={}", sessionId, order.clientOrderId(),
                    order.state(), execTypeChar, sent);
        } catch (Exception e) {
            log.error("could not send ExecutionReport for {}", order.clientOrderId(), e);
        }
    }

    public void sendReject(SessionID sessionId, String clientOrderId, String symbol, String reason) {
        try {
            ExecutionReport report = new ExecutionReport(
                    new OrderID(clientOrderId == null ? "UNKNOWN" : clientOrderId),
                    new ExecID("REJ-" + UUID.randomUUID()),
                    new quickfix.field.ExecType(quickfix.field.ExecType.REJECTED),
                    new OrdStatus(OrdStatus.REJECTED),
                    new quickfix.field.Side(quickfix.field.Side.BUY),
                    new LeavesQty(0),
                    new CumQty(0),
                    new AvgPx(0));
            if (clientOrderId != null) {
                report.set(new ClOrdID(clientOrderId));
            }
            if (symbol != null) {
                report.set(new Symbol(symbol));
            }
            report.set(new Text(reason));
            report.set(new TransactTime(LocalDateTime.now()));
            Session.sendToTarget(report, sessionId);
            log.info("FIX out -> {} business reject for {}: {}", sessionId, clientOrderId, reason);
        } catch (Exception e) {
            log.error("could not send business reject", e);
        }
    }

    public void sendCancelReject(SessionID sessionId, String origClientOrderId, String clOrdId, String reason) {
        try {
            OrderCancelReject reject = new OrderCancelReject(
                    new OrderID(origClientOrderId),
                    new ClOrdID(clOrdId),
                    new OrigClOrdID(origClientOrderId),
                    new OrdStatus(OrdStatus.REJECTED),
                    new quickfix.field.CxlRejResponseTo(quickfix.field.CxlRejResponseTo.ORDER_CANCEL_REQUEST));
            reject.set(new Text(reason));
            reject.set(new quickfix.field.CxlRejReason(quickfix.field.CxlRejReason.OTHER));
            reject.set(new TransactTime(LocalDateTime.now()));
            Session.sendToTarget(reject, sessionId);
            log.info("FIX out -> {} OrderCancelReject for {}: {}", sessionId, origClientOrderId, reason);
        } catch (Exception e) {
            log.error("could not send OrderCancelReject", e);
        }
    }

    private static ExecType execTypeFor(OrderState state) {
        return switch (state) {
            case NEW, PENDING_NEW, WORKING -> ExecType.NEW;
            case PARTIALLY_FILLED -> ExecType.PARTIAL_FILL;
            case FILLED -> ExecType.FILL;
            case PENDING_CANCEL -> ExecType.CANCELED;
            case PENDING_REPLACE -> ExecType.REPLACED;
            case CANCELED -> ExecType.CANCELED;
            case REJECTED -> ExecType.REJECTED;
            case EXPIRED -> ExecType.EXPIRED;
        };
    }

    private static char fixExecType(ExecType execType, OrderState state) {
        return switch (execType) {
            case NEW -> quickfix.field.ExecType.NEW;
            case PARTIAL_FILL -> quickfix.field.ExecType.PARTIAL_FILL;
            case FILL -> quickfix.field.ExecType.FILL;
            case CANCELED -> quickfix.field.ExecType.CANCELED;
            case REPLACED -> quickfix.field.ExecType.REPLACED;
            case CANCEL_REJECTED -> quickfix.field.ExecType.REJECTED;
            case REPLACE_REJECTED -> quickfix.field.ExecType.REJECTED;
            case REJECTED -> quickfix.field.ExecType.REJECTED;
            case EXPIRED -> quickfix.field.ExecType.EXPIRED;
        };
    }

    private static char fixOrdStatus(OrderState state) {
        return switch (state) {
            case NEW, PENDING_NEW -> OrdStatus.PENDING_NEW;
            case WORKING -> OrdStatus.NEW;
            case PENDING_CANCEL -> OrdStatus.PENDING_CANCEL;
            case PENDING_REPLACE -> OrdStatus.PENDING_REPLACE;
            case PARTIALLY_FILLED -> OrdStatus.PARTIALLY_FILLED;
            case FILLED -> OrdStatus.FILLED;
            case CANCELED -> OrdStatus.CANCELED;
            case REJECTED -> OrdStatus.REJECTED;
            case EXPIRED -> OrdStatus.EXPIRED;
        };
    }
}
