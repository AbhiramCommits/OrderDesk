package com.orderdesk.service.fix;

import java.time.LocalDateTime;

import com.orderdesk.core.domain.CancelRequest;
import com.orderdesk.core.domain.Order;
import com.orderdesk.core.domain.OrderRequest;
import com.orderdesk.core.domain.ReplaceRequest;
import com.orderdesk.service.config.OrderDeskProperties;
import com.orderdesk.service.order.FixSessionContext;
import com.orderdesk.service.order.OrderRejectedException;
import com.orderdesk.service.metrics.AckLatencyMetrics;
import com.orderdesk.service.order.OrderService;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import quickfix.Application;
import quickfix.DefaultMessageFactory;
import quickfix.DoNotSend;
import quickfix.FieldNotFound;
import quickfix.FileStoreFactory;
import quickfix.IncorrectDataFormat;
import quickfix.IncorrectTagValue;
import quickfix.Message;
import quickfix.ScreenLogFactory;
import quickfix.SessionID;
import quickfix.SessionSettings;
import quickfix.ThreadedSocketAcceptor;
import quickfix.UnsupportedMessageType;
import quickfix.field.MsgSeqNum;
import quickfix.field.MsgType;
import quickfix.fix44.NewOrderSingle;
import quickfix.fix44.OrderCancelReplaceRequest;
import quickfix.fix44.OrderCancelRequest;

/**
 * FIX 4.4 acceptor for client order flow. Every message goes through the same
 * domain service and persisted state machine as the REST blotter. Malformed
 * messages produce ExecutionReport / OrderCancelReject business rejects, never
 * session disconnects.
 */
@Component
@ConditionalOnProperty(name = "orderdesk.fix.enabled", havingValue = "true", matchIfMissing = true)
public class FixGatewayApplication implements Application {

    private static final Logger log = LoggerFactory.getLogger(FixGatewayApplication.class);

    private final OrderDeskProperties properties;
    private final OrderService orderService;
    private final ClientSessionRegistry clientSessions;
    private final FixOutboundNotifier notifier;
    private final AckLatencyMetrics ackLatency;
    private volatile ThreadedSocketAcceptor acceptor;

    public FixGatewayApplication(OrderDeskProperties properties, OrderService orderService,
                                 ClientSessionRegistry clientSessions, FixOutboundNotifier notifier,
                                 AckLatencyMetrics ackLatency) {
        this.properties = properties;
        this.orderService = orderService;
        this.clientSessions = clientSessions;
        this.notifier = notifier;
        this.ackLatency = ackLatency;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        try {
            SessionSettings settings = FixSettingsFactory.acceptor(properties);
            acceptor = new ThreadedSocketAcceptor(this, new FileStoreFactory(settings), settings,
                    new ScreenLogFactory(properties.getFix().isLogMessages(),
                    properties.getFix().isLogMessages(), properties.getFix().isLogMessages(), false),
                    new DefaultMessageFactory());
            acceptor.start();
            log.info("FIX 4.4 acceptor listening on port {} for clients {}", properties.getFix().getAcceptorPort(),
                    properties.getFix().getClientSessions());
        } catch (Exception e) {
            log.error("Could not start FIX acceptor", e);
        }
    }

    @PreDestroy
    public void stop() {
        if (acceptor != null) {
            acceptor.stop(true);
        }
    }

    @Override
    public void onCreate(SessionID sessionId) {
        log.info("FIX client session created: {}", sessionId);
    }

    @Override
    public void onLogon(SessionID sessionId) {
        log.info("FIX client session UP: {}", sessionId);
    }

    @Override
    public void onLogout(SessionID sessionId) {
        log.info("FIX client session DOWN: {}", sessionId);
    }

    @Override
    public void toAdmin(Message message, SessionID sessionId) {
        // QuickFIX/J manages logon/heartbeat details
    }

    @Override
    public void fromAdmin(Message message, SessionID sessionId)
            throws FieldNotFound, IncorrectDataFormat, IncorrectTagValue, quickfix.RejectLogon {
        // session-level admin messages handled by QuickFIX/J
    }

    @Override
    public void toApp(Message message, SessionID sessionId) throws DoNotSend {
        // logged by ScreenLogFactory
    }

    @Override
    public void fromApp(Message message, SessionID sessionId)
            throws FieldNotFound, IncorrectDataFormat, IncorrectTagValue, UnsupportedMessageType {
        String msgType = safeMsgType(message);
        String actor = "FIX:" + sessionId.getTargetCompID();
        try {
            switch (msgType) {
                case MsgType.ORDER_SINGLE -> handleNewOrderSingle((NewOrderSingle) message, sessionId, actor);
                case MsgType.ORDER_CANCEL_REQUEST -> handleCancel((OrderCancelRequest) message, sessionId, actor);
                case MsgType.ORDER_CANCEL_REPLACE_REQUEST ->
                        handleReplace((OrderCancelReplaceRequest) message, sessionId, actor);
                default -> {
                    log.warn("unsupported inbound FIX message type {} on {}", msgType, sessionId);
                    notifier.sendReject(sessionId, null, null, "unsupported MsgType " + msgType);
                }
            }
        } catch (FixValidationException e) {
            log.warn("validation reject on {}: {}", sessionId, e.getMessage());
            notifier.sendReject(sessionId, safeClOrdId(message), safeSymbol(message), e.getMessage());
        } catch (OrderRejectedException e) {
            log.info("business reject on {}: {}", sessionId, e.reason());
            if (MsgType.ORDER_CANCEL_REQUEST.equals(msgType)
                    || MsgType.ORDER_CANCEL_REPLACE_REQUEST.equals(msgType)) {
                notifier.sendCancelReject(sessionId, safeOrigClOrdId(message), safeClOrdId(message), e.reason());
            } else {
                notifier.sendReject(sessionId, safeClOrdId(message), safeSymbol(message), e.reason());
            }
        } catch (Exception e) {
            log.error("error handling FIX message on {}", sessionId, e);
            notifier.sendReject(sessionId, safeClOrdId(message), safeSymbol(message),
                    "internal error processing order");
        }
    }

    private void handleNewOrderSingle(NewOrderSingle message, SessionID sessionId, String actor)
            throws FieldNotFound {
        long receivedNanos = System.nanoTime();
        OrderRequest request = FixMessageMapper.toOrderRequest(message);
        FixSessionContext context = new FixSessionContext(sessionId.toString(),
                message.getHeader().getInt(MsgSeqNum.FIELD));
        Order order = orderService.handleNew(request, context, actor);
        clientSessions.bind(order.id(), sessionId);
        ackLatency.markReceived(order.id(), receivedNanos);
        notifier.send(order, sessionId);
    }

    private void handleCancel(OrderCancelRequest message, SessionID sessionId, String actor)
            throws FieldNotFound {
        CancelRequest request = FixMessageMapper.toCancelRequest(message);
        Order order = orderService.handleCancelByClientOrderId(request.origClientOrderId(), actor);
        clientSessions.bind(order.id(), sessionId);
        notifier.send(order, sessionId);
    }

    private void handleReplace(OrderCancelReplaceRequest message, SessionID sessionId, String actor)
            throws FieldNotFound {
        ReplaceRequest request = FixMessageMapper.toReplaceRequest(message);
        Order order = orderService.handleReplaceByClientOrderId(request.origClientOrderId(),
                request.qty(), request.limitPrice(), actor);
        clientSessions.bind(order.id(), sessionId);
        notifier.send(order, sessionId);
    }

    private static String safeMsgType(Message message) {
        try {
            return message.getHeader().getString(MsgType.FIELD);
        } catch (Exception e) {
            return "?";
        }
    }

    private static String safeClOrdId(Message message) {
        try {
            return message.getString(quickfix.field.ClOrdID.FIELD);
        } catch (Exception e) {
            return null;
        }
    }

    private static String safeOrigClOrdId(Message message) {
        try {
            return message.getString(quickfix.field.OrigClOrdID.FIELD);
        } catch (Exception e) {
            return null;
        }
    }

    private static String safeSymbol(Message message) {
        try {
            return message.getString(quickfix.field.Symbol.FIELD);
        } catch (Exception e) {
            return null;
        }
    }
}
