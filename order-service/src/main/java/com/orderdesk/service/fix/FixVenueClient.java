package com.orderdesk.service.fix;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import com.orderdesk.core.domain.ExecType;
import com.orderdesk.core.domain.ExecutionReport;
import com.orderdesk.core.domain.Order;
import com.orderdesk.service.config.OrderDeskProperties;
import com.orderdesk.service.order.OrderDispatcher;
import com.orderdesk.service.routing.VenueExecutionHandler;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.ObjectProvider;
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
import quickfix.Session;
import quickfix.SessionID;
import quickfix.SessionSettings;
import quickfix.SocketInitiator;
import quickfix.UnsupportedMessageType;
import quickfix.field.Account;
import quickfix.field.ClOrdID;
import quickfix.field.HandlInst;
import quickfix.field.OrdType;
import quickfix.field.OrderQty;
import quickfix.field.OrigClOrdID;
import quickfix.field.Price;
import quickfix.field.Symbol;
import quickfix.field.TimeInForce;
import quickfix.field.TransactTime;
import quickfix.fix44.NewOrderSingle;
import quickfix.fix44.OrderCancelReplaceRequest;
import quickfix.fix44.OrderCancelRequest;
import quickfix.fix44.OrderCancelReject;

/**
 * Outbound FIX 4.4 initiator to every simulated venue. Venue execution reports
 * re-enter the same {@link OrderService} state machine as client flow.
 */
@Component
@ConditionalOnProperty(name = "orderdesk.fix.enabled", havingValue = "true", matchIfMissing = true)
public class FixVenueClient implements Application {

    private static final Logger log = LoggerFactory.getLogger(FixVenueClient.class);

    private final OrderDeskProperties properties;
    private final ObjectProvider<VenueExecutionHandler> reportHandler;
    private final String runTag = Long.toHexString(System.currentTimeMillis());
    private final Map<String, SessionID> sessions = new ConcurrentHashMap<>();
    private final Map<String, ChildRef> childRefs = new ConcurrentHashMap<>();
    private final Map<UUID, Map<String, String>> latestChildByVenue = new ConcurrentHashMap<>();
    private final Map<String, AtomicLong> sentByVenue = new ConcurrentHashMap<>();
    private final Map<String, AtomicLong> rejectedByVenue = new ConcurrentHashMap<>();
    private volatile SocketInitiator initiator;

    public FixVenueClient(OrderDeskProperties properties, ObjectProvider<VenueExecutionHandler> reportHandler) {
        this.properties = properties;
        this.reportHandler = reportHandler;
        for (OrderDeskProperties.Venue venue : properties.getFix().getVenues()) {
            sessions.put(venue.getId(), new SessionID("FIX.4.4", "ORDERDESK", venue.getId()));
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        try {
            SessionSettings settings = FixSettingsFactory.initiators(properties);
            initiator = new SocketInitiator(this, new FileStoreFactory(settings), settings,
                    new ScreenLogFactory(properties.getFix().isLogMessages(),
                            properties.getFix().isLogMessages(), properties.getFix().isLogMessages(), false),
                    new DefaultMessageFactory());
            initiator.start();
            log.info("FIX venue initiators started for {} venues", sessions.size());
        } catch (Exception e) {
            log.error("Could not start FIX venue initiators", e);
        }
    }

    @PreDestroy
    public void stop() {
        if (initiator != null) {
            initiator.stop(true);
        }
    }

    public boolean sendNew(String venueId, Order order, String childClOrdId, BigDecimal limitPrice,
                           BigDecimal qty) {
        try {
            SessionID sid = sessions.get(venueId);
            if (sid == null) {
                log.warn("unknown venue {}", venueId);
                return false;
            }
            NewOrderSingle nos = new NewOrderSingle(
                    new ClOrdID(childClOrdId),
                    new quickfix.field.Side(FixMessageMapper.toFixSide(order.side())),
                    new TransactTime(LocalDateTime.now()),
                    new OrdType(FixMessageMapper.toFixOrderType(order.orderType())));
            nos.set(new Symbol(order.symbol()));
            nos.set(new OrderQty(qty.doubleValue()));
            nos.set(new TimeInForce(FixMessageMapper.toFixTif(order.timeInForce())));
            nos.set(new Account(order.account()));
            nos.set(new HandlInst(HandlInst.AUTOMATED_EXECUTION_ORDER_PRIVATE_NO_BROKER_INTERVENTION));
            if (limitPrice != null) {
                nos.set(new Price(limitPrice.doubleValue()));
            }
            childRefs.put(childClOrdId, new ChildRef(order.id(), venueId));
            latestChildByVenue.computeIfAbsent(order.id(), k -> new ConcurrentHashMap<>()).put(venueId, childClOrdId);
            boolean sent = Session.sendToTarget(nos, sid);
            sentByVenue.computeIfAbsent(venueId, k -> new AtomicLong()).incrementAndGet();
            if (!sent) {
                log.warn("venue {} session not logged on; order {} left pending", venueId, order.clientOrderId());
            }
            return sent;
        } catch (Exception e) {
            log.error("failed to send order {} to {}", order.clientOrderId(), venueId, e);
            return false;
        }
    }

    public void sendCancel(Order order) {
        Map<String, String> children = latestChildByVenue.get(order.id());
        if (children == null || children.isEmpty()) {
            log.info("no venue child order for {} to cancel", order.clientOrderId());
            return;
        }
        children.forEach((venue, childId) -> {
            try {
                OrderCancelRequest request = new OrderCancelRequest(
                        new OrigClOrdID(childId),
                        new ClOrdID("CXL-" + childId),
                        new quickfix.field.Side(FixMessageMapper.toFixSide(order.side())),
                        new TransactTime(LocalDateTime.now()));
                request.set(new Symbol(order.symbol()));
                request.set(new OrderQty(order.leavesQty().doubleValue()));
                Session.sendToTarget(request, sessions.get(venue));
            } catch (Exception e) {
                log.error("cancel send failed for {} on {}", order.clientOrderId(), venue, e);
            }
        });
    }

    public void sendReplace(Order order, BigDecimal newQty, BigDecimal newLimitPrice) {
        Map<String, String> children = latestChildByVenue.get(order.id());
        if (children == null || children.isEmpty()) {
            log.info("no venue child order for {} to replace", order.clientOrderId());
            return;
        }
        children.forEach((venue, childId) -> {
            try {
                OrderCancelReplaceRequest request = new OrderCancelReplaceRequest(
                        new OrigClOrdID(childId),
                        new ClOrdID(childId),
                        new quickfix.field.Side(FixMessageMapper.toFixSide(order.side())),
                        new TransactTime(LocalDateTime.now()),
                        new OrdType(FixMessageMapper.toFixOrderType(order.orderType())));
                request.set(new HandlInst(HandlInst.AUTOMATED_EXECUTION_ORDER_PRIVATE_NO_BROKER_INTERVENTION));
                request.set(new Symbol(order.symbol()));
                request.set(new OrderQty(newQty.doubleValue()));
                if (newLimitPrice != null) {
                    request.set(new Price(newLimitPrice.doubleValue()));
                }
                Session.sendToTarget(request, sessions.get(venue));
            } catch (Exception e) {
                log.error("replace send failed for {} on {}", order.clientOrderId(), venue, e);
            }
        });
    }

    @Override
    public void onCreate(SessionID sessionId) {
        log.info("FIX venue session created: {}", sessionId);
    }

    @Override
    public void onLogon(SessionID sessionId) {
        log.info("FIX venue session UP: {}", sessionId);
    }

    @Override
    public void onLogout(SessionID sessionId) {
        log.warn("FIX venue session DOWN: {}", sessionId);
    }

    @Override
    public void toAdmin(Message message, SessionID sessionId) {
        // heartbeats and logon are handled by QuickFIX/J
    }

    @Override
    public void fromAdmin(Message message, SessionID sessionId)
            throws FieldNotFound, IncorrectDataFormat, IncorrectTagValue, quickfix.RejectLogon {
        // logon/logout are handled by onLogon/onLogout
    }

    @Override
    public void toApp(Message message, SessionID sessionId) throws DoNotSend {
        // outbound order messages are logged by the screen log factory
    }

    @Override
    public void fromApp(Message message, SessionID sessionId)
            throws FieldNotFound, IncorrectDataFormat, IncorrectTagValue, UnsupportedMessageType {
        try {
            if (message instanceof quickfix.fix44.ExecutionReport report) {
                applyExecutionReport(report, sessionId);
            } else if (message instanceof OrderCancelReject reject) {
                applyCancelReject(reject, sessionId);
            } else {
                log.warn("unsupported message from venue {}: {}", sessionId, message.getClass().getSimpleName());
            }
        } catch (Exception e) {
            log.error("failed to process venue message on {}", sessionId, e);
        }
    }

    private void applyExecutionReport(quickfix.fix44.ExecutionReport message, SessionID sessionId)
            throws FieldNotFound {
        String childClOrdId = message.isSetField(ClOrdID.FIELD) ? message.getString(ClOrdID.FIELD) : null;
        ChildRef ref = lookup(childClOrdId);
        if (ref == null) {
            log.warn("execution report for unknown child order {} on {}", childClOrdId, sessionId);
            return;
        }
        String venue = ref.venue();
        ExecType type = mapExecType(message.getChar(quickfix.field.ExecType.FIELD));
        if (type == null) {
            log.debug("ignoring venue exec type {} for {}", message.getChar(quickfix.field.ExecType.FIELD),
                    childClOrdId);
            return;
        }
        BigDecimal lastQty = message.isSetField(quickfix.field.LastQty.FIELD)
                ? message.getDecimal(quickfix.field.LastQty.FIELD) : BigDecimal.ZERO;
        BigDecimal lastPx = message.isSetField(quickfix.field.LastPx.FIELD)
                ? message.getDecimal(quickfix.field.LastPx.FIELD) : BigDecimal.ZERO;
        if (type == ExecType.REPLACED) {
            lastQty = message.isSetField(quickfix.field.OrderQty.FIELD)
                    ? message.getDecimal(quickfix.field.OrderQty.FIELD) : lastQty;
            lastPx = message.isSetField(quickfix.field.Price.FIELD)
                    ? message.getDecimal(quickfix.field.Price.FIELD) : lastPx;
        }
        String text = message.isSetField(quickfix.field.Text.FIELD)
                ? message.getString(quickfix.field.Text.FIELD) : null;
        String execId = venue + "-" + childClOrdId + "-" + message.getString(quickfix.field.ExecID.FIELD);
        if (type == ExecType.REJECTED) {
            rejectedByVenue.computeIfAbsent(venue, k -> new AtomicLong()).incrementAndGet();
        }
        ExecutionReport report = new ExecutionReport(execId, ref.orderId(), venue, type, lastQty, lastPx,
                Instant.now(), raw(message), text);
        reportHandler.getObject().handle(report, "FIX:" + venue);
    }

    private void applyCancelReject(OrderCancelReject message, SessionID sessionId) throws FieldNotFound {
        String orig = message.isSetField(OrigClOrdID.FIELD) ? message.getString(OrigClOrdID.FIELD) : null;
        ChildRef ref = lookup(orig);
        if (ref == null) {
            log.warn("cancel reject for unknown order {} on {}", orig, sessionId);
            return;
        }
        String text = message.isSetField(quickfix.field.Text.FIELD)
                ? message.getString(quickfix.field.Text.FIELD) : "cancel rejected by venue";
        String clOrdId = message.isSetField(quickfix.field.ClOrdID.FIELD)
                ? message.getString(quickfix.field.ClOrdID.FIELD) : UUID.randomUUID().toString();
        String execId = ref.venue() + "-CXLREJ-" + clOrdId;
        reportHandler.getObject().handle(new ExecutionReport(execId, ref.orderId(), ref.venue(),
                ExecType.CANCEL_REJECTED, BigDecimal.ZERO, BigDecimal.ZERO, Instant.now(), raw(message), text),
                "FIX:" + ref.venue());
    }

    private ChildRef lookup(String childClOrdId) {
        if (childClOrdId == null) {
            return null;
        }
        ChildRef ref = childRefs.get(childClOrdId);
        if (ref != null) {
            return ref;
        }
        return parseChildId(childClOrdId).orElse(null);
    }

    public static Optional<ChildRef> parseChildId(String childClOrdId) {
        String[] parts = childClOrdId.split("\\.");
        if (parts.length >= 4 && "OD".equals(parts[0])) {
            try {
                return Optional.of(new ChildRef(UUID.fromString(parts[1]), parts[2]));
            } catch (IllegalArgumentException ignored) {
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    public String nextChildId(UUID orderId, String venue) {
        Map<String, String> byVenue = latestChildByVenue.computeIfAbsent(orderId, k -> new ConcurrentHashMap<>());
        int seq = byVenue.size() + 1;
        String id = "OD." + orderId + "." + venue + "." + seq + "." + runTag;
        byVenue.put(venue, id);
        return id;
    }

    public List<OrderDispatcher.VenueStatus> status() {
        List<OrderDispatcher.VenueStatus> result = new ArrayList<>();
        for (OrderDeskProperties.Venue venue : properties.getFix().getVenues()) {
            SessionID sid = sessions.get(venue.getId());
            boolean up = false;
            try {
                Session session = Session.lookupSession(sid);
                up = session != null && session.isLoggedOn();
            } catch (Exception ignored) {
                // session not started yet
            }
            result.add(new OrderDispatcher.VenueStatus(venue.getId(), up,
                    sentByVenue.getOrDefault(venue.getId(), new AtomicLong()).get(),
                    rejectedByVenue.getOrDefault(venue.getId(), new AtomicLong()).get()));
        }
        return result;
    }

    private static ExecType mapExecType(char fixExecType) {
        return switch (fixExecType) {
            case quickfix.field.ExecType.NEW -> ExecType.NEW;
            case quickfix.field.ExecType.PARTIAL_FILL -> ExecType.PARTIAL_FILL;
            case quickfix.field.ExecType.FILL -> ExecType.FILL;
            case quickfix.field.ExecType.CANCELED -> ExecType.CANCELED;
            case quickfix.field.ExecType.REPLACED -> ExecType.REPLACED;
            case quickfix.field.ExecType.REJECTED -> ExecType.REJECTED;
            case quickfix.field.ExecType.EXPIRED -> ExecType.EXPIRED;
            default -> null;
        };
    }

    private static String raw(Message message) {
        return message.toString().replace('\u0001', '|');
    }

    public record ChildRef(UUID orderId, String venue) {
    }
}
