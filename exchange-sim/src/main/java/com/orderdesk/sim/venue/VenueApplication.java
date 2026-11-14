package com.orderdesk.sim.venue;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import com.orderdesk.sim.config.VenueConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import quickfix.Application;
import quickfix.DoNotSend;
import quickfix.FieldNotFound;
import quickfix.IncorrectDataFormat;
import quickfix.IncorrectTagValue;
import quickfix.Message;
import quickfix.RejectLogon;
import quickfix.Session;
import quickfix.SessionID;
import quickfix.UnsupportedMessageType;
import quickfix.field.AvgPx;
import quickfix.field.ClOrdID;
import quickfix.field.CumQty;
import quickfix.field.CxlRejResponseTo;
import quickfix.field.ExecID;
import quickfix.field.ExecType;
import quickfix.field.LastPx;
import quickfix.field.LastQty;
import quickfix.field.LeavesQty;
import quickfix.field.OrdStatus;
import quickfix.field.OrdType;
import quickfix.field.OrderID;
import quickfix.field.OrderQty;
import quickfix.field.OrigClOrdID;
import quickfix.field.Price;
import quickfix.field.Side;
import quickfix.field.Symbol;
import quickfix.field.Text;
import quickfix.field.TransactTime;
import quickfix.fix44.ExecutionReport;
import quickfix.fix44.NewOrderSingle;
import quickfix.fix44.OrderCancelReplaceRequest;
import quickfix.fix44.OrderCancelReject;
import quickfix.fix44.OrderCancelRequest;

/**
 * One simulated exchange venue. Behaviour is entirely driven by venues.yml:
 * ack latency, fill probability, partial fills, reject rate and a price offset.
 */
public class VenueApplication implements Application {

    private static final Logger log = LoggerFactory.getLogger(VenueApplication.class);

    private final VenueConfig config;
    private final VenueStats stats;
    private final ScheduledExecutorService scheduler;
    private final Random random;
    private final SessionID sessionId;
    private final Map<String, SimOrder> orders = new ConcurrentHashMap<>();
    private final AtomicLong execCounter = new AtomicLong();

    public VenueApplication(VenueConfig config, VenueStats stats) {
        this.config = config;
        this.stats = stats;
        this.scheduler = Executors.newScheduledThreadPool(4, runnable -> {
            Thread thread = new Thread(runnable, "sim-" + config.getId() + "-fill");
            thread.setDaemon(true);
            return thread;
        });
        this.random = new Random(config.getId().hashCode() * 31L + 17L);
        this.sessionId = new SessionID("FIX.4.4", config.getId(), "ORDERDESK");
    }

    public void shutdown() {
        scheduler.shutdownNow();
    }

    @Override
    public void onCreate(SessionID sessionId) {
        log.info("[{}] FIX acceptor session created: {}", config.getId(), sessionId);
    }

    @Override
    public void onLogon(SessionID sessionId) {
        log.info("[{}] client logged on: {}", config.getId(), sessionId);
    }

    @Override
    public void onLogout(SessionID sessionId) {
        log.info("[{}] client logged out: {}", config.getId(), sessionId);
    }

    @Override
    public void toAdmin(Message message, SessionID sessionId) {
        // QuickFIX/J manages logon and heartbeats
    }

    @Override
    public void fromAdmin(Message message, SessionID sessionId)
            throws FieldNotFound, IncorrectDataFormat, IncorrectTagValue, RejectLogon {
        // logon/logout handled above
    }

    @Override
    public void toApp(Message message, SessionID sessionId) throws DoNotSend {
        // ScreenLogFactory prints the outgoing message
    }

    @Override
    public void fromApp(Message message, SessionID sessionId)
            throws FieldNotFound, IncorrectDataFormat, IncorrectTagValue, UnsupportedMessageType {
        try {
            if (message instanceof NewOrderSingle newOrder) {
                handleNew(newOrder);
            } else if (message instanceof OrderCancelRequest cancel) {
                handleCancel(cancel);
            } else if (message instanceof OrderCancelReplaceRequest replace) {
                handleReplace(replace);
            }
        } catch (Exception e) {
            log.error("[{}] failed to process {}", config.getId(), message.getClass().getSimpleName(), e);
        }
    }

    private void handleNew(NewOrderSingle message) throws FieldNotFound {
        String clOrdId = message.getString(ClOrdID.FIELD);
        SimOrder order = new SimOrder();
        order.clOrdId = clOrdId;
        order.side = message.getChar(Side.FIELD);
        order.qty = message.getDecimal(OrderQty.FIELD);
        order.price = message.isSetField(Price.FIELD) ? message.getDecimal(Price.FIELD) : null;
        order.orderType = message.getChar(OrdType.FIELD);
        order.symbol = message.getString(Symbol.FIELD);
        order.leavesQty = order.qty;
        orders.put(clOrdId, order);
        stats.ordersSeen.incrementAndGet();
        stats.working.incrementAndGet();
        log.info("[{}] NEW {} {} qty={} px={} symbol={}", config.getId(), clOrdId,
                order.side == Side.BUY ? "BUY" : "SELL", order.qty, order.price, order.symbol);

        receiveDelay();
        if (roll(config.getRejectRate())) {
            order.state = State.REJECTED;
            stats.working.decrementAndGet();
            stats.rejected.incrementAndGet();
            schedule(() -> sendReject(order, "SIM_REJECT: venue " + config.getId() + " rejected order"), 0);
            return;
        }
        schedule(() -> sendAck(order), 0);
        if (roll(config.getFillProbability())) {
            schedule(() -> fill(order), config.getAckLatencyMs() + config.getFillDelayMs());
        }
    }

    private void fill(SimOrder order) {
        synchronized (order) {
            if (order.state != State.WORKING && order.state != State.PARTIALLY_FILLED) {
                return;
            }
            if (order.leavesQty.signum() <= 0) {
                return;
            }
            BigDecimal quote = quotePrice();
            if (order.orderType == OrdType.LIMIT && order.price != null) {
                boolean crosses = order.side == Side.BUY ? quote.compareTo(order.price) <= 0
                        : quote.compareTo(order.price) >= 0;
                if (!crosses) {
                    order.state = State.REJECTED;
                    stats.working.decrementAndGet();
                    stats.rejected.incrementAndGet();
                    sendReject(order, "SIM_REJECT: no cross at limit " + order.price);
                    return;
                }
            }
            if (!order.partialDone && roll(config.getPartialFillProbability())
                    && order.leavesQty.compareTo(new BigDecimal("2")) > 0) {
                BigDecimal half = order.leavesQty.multiply(new BigDecimal(randomInRange(0.4, 0.6)))
                        .setScale(2, RoundingMode.DOWN);
                if (half.signum() <= 0) {
                    half = order.leavesQty;
                }
                order.partialDone = true;
                applyFill(order, half, quote, false);
                schedule(() -> fill(order), Math.max(1, config.getAckLatencyMs() / 2));
            } else {
                applyFill(order, order.leavesQty, quote, true);
            }
        }
    }

    private void applyFill(SimOrder order, BigDecimal qty, BigDecimal px, boolean complete) {
        BigDecimal newCum = order.cumQty.add(qty);
        BigDecimal newLeaves = order.qty.subtract(newCum).max(BigDecimal.ZERO);
        BigDecimal avg = newCum.signum() == 0 ? BigDecimal.ZERO
                : order.notional.add(qty.multiply(px)).divide(newCum, 6, RoundingMode.HALF_UP);
        order.notional = order.notional.add(qty.multiply(px));
        order.cumQty = newCum;
        order.leavesQty = newLeaves;
        order.state = newLeaves.signum() == 0 ? State.FILLED : State.PARTIALLY_FILLED;
        if (order.state == State.FILLED) {
            stats.working.decrementAndGet();
            stats.filled.incrementAndGet();
        }
        sendExecution(order, complete ? ExecType.FILL : ExecType.PARTIAL_FILL,
                order.state == State.FILLED ? OrdStatus.FILLED : OrdStatus.PARTIALLY_FILLED,
                qty, px, avg, "fill on " + config.getId());
        log.info("[{}] FILL {} qty={} px={} cum={} leaves={}", config.getId(), order.clOrdId, qty, px,
                order.cumQty, order.leavesQty);
    }

    private void sendAck(SimOrder order) {
        synchronized (order) {
            if (order.state != State.WORKING) {
                return;
            }
            sendExecution(order, ExecType.NEW, OrdStatus.NEW, BigDecimal.ZERO, BigDecimal.ZERO,
                    BigDecimal.ZERO, "accepted");
            order.acked = true;
            log.info("[{}] ACK {} leaves={}", config.getId(), order.clOrdId, order.leavesQty);
        }
    }

    private void sendReject(SimOrder order, String reason) {
        sendExecution(order, ExecType.REJECTED, OrdStatus.REJECTED, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, reason);
        log.info("[{}] REJECT {}: {}", config.getId(), order.clOrdId, reason);
    }

    private void handleCancel(OrderCancelRequest message) throws FieldNotFound {
        String orig = message.getString(OrigClOrdID.FIELD);
        String clOrdId = message.isSetField(ClOrdID.FIELD) ? message.getString(ClOrdID.FIELD) : orig;
        SimOrder order = orders.get(orig);
        if (order == null) {
            sendCancelReject(orig, clOrdId, "unknown order " + orig);
            return;
        }
        synchronized (order) {
            if (order.state == State.FILLED) {
                sendCancelReject(orig, clOrdId, "too late to cancel: order already filled");
                return;
            }
            if (order.state == State.CANCELED) {
                sendCancelReject(orig, clOrdId, "order already canceled");
                return;
            }
            order.state = State.CANCELED;
            order.leavesQty = BigDecimal.ZERO;
            stats.working.decrementAndGet();
            stats.canceled.incrementAndGet();
            sendExecution(order, ExecType.CANCELED, OrdStatus.CANCELED, BigDecimal.ZERO, BigDecimal.ZERO,
                    order.avgPx(), "canceled on " + config.getId());
            log.info("[{}] CANCELED {}", config.getId(), orig);
        }
    }

    private void handleReplace(OrderCancelReplaceRequest message) throws FieldNotFound {
        String orig = message.getString(OrigClOrdID.FIELD);
        SimOrder order = orders.get(orig);
        if (order == null) {
            sendCancelReject(orig, orig, "unknown order " + orig);
            return;
        }
        synchronized (order) {
            if (order.state == State.FILLED || order.state == State.CANCELED) {
                sendExecution(order, ExecType.REJECTED, OrdStatus.REJECTED, BigDecimal.ZERO, BigDecimal.ZERO,
                        order.avgPx(), "cannot replace terminal order");
                return;
            }
            if (message.isSetField(OrderQty.FIELD)) {
                order.qty = message.getDecimal(OrderQty.FIELD);
            }
            if (message.isSetField(Price.FIELD)) {
                order.price = message.getDecimal(Price.FIELD);
            }
            order.leavesQty = order.qty.subtract(order.cumQty).max(BigDecimal.ZERO);
            order.state = order.cumQty.signum() > 0 ? State.PARTIALLY_FILLED : State.WORKING;
            sendExecution(order, ExecType.REPLACED, OrdStatus.NEW, BigDecimal.ZERO, BigDecimal.ZERO,
                    order.avgPx(), "replaced");
            log.info("[{}] REPLACED {} qty={} px={}", config.getId(), orig, order.qty, order.price);
        }
    }

    private void sendExecution(SimOrder order, char execType, char ordStatus, BigDecimal lastQty,
                               BigDecimal lastPx, BigDecimal avgPx, String text) {
        try {
            ExecutionReport report = new ExecutionReport(
                    new OrderID(order.clOrdId),
                    new ExecID(config.getId() + "-" + execCounter.incrementAndGet()),
                    new ExecType(execType),
                    new OrdStatus(ordStatus),
                    new Side(order.side),
                    new LeavesQty(order.leavesQty.doubleValue()),
                    new CumQty(order.cumQty.doubleValue()),
                    new AvgPx(avgPx.doubleValue()));
            report.set(new ClOrdID(order.clOrdId));
            report.set(new Symbol(order.symbol));
            report.set(new OrderQty(order.qty.doubleValue()));
            if (order.price != null) {
                report.set(new Price(order.price.doubleValue()));
            }
            if (lastQty.signum() > 0) {
                report.set(new LastQty(lastQty.doubleValue()));
                report.set(new LastPx(lastPx.doubleValue()));
            }
            if (text != null) {
                report.set(new Text(text));
            }
            report.set(new TransactTime(LocalDateTime.now()));
            Session.sendToTarget(report, sessionId);
        } catch (Exception e) {
            log.error("[{}] could not send execution report", config.getId(), e);
        }
    }

    private void sendCancelReject(String origClOrdId, String clOrdId, String reason) {
        try {
            OrderCancelReject reject = new OrderCancelReject(
                    new OrderID(origClOrdId),
                    new ClOrdID(clOrdId),
                    new OrigClOrdID(origClOrdId),
                    new OrdStatus(OrdStatus.REJECTED),
                    new CxlRejResponseTo(CxlRejResponseTo.ORDER_CANCEL_REQUEST));
            reject.set(new Text(reason));
            reject.set(new TransactTime(LocalDateTime.now()));
            Session.sendToTarget(reject, sessionId);
            log.info("[{}] CANCEL REJECT {}: {}", config.getId(), origClOrdId, reason);
        } catch (Exception e) {
            log.error("[{}] could not send cancel reject", config.getId(), e);
        }
    }

    private void schedule(Runnable task, long extraDelayMs) {
        long delay = config.getAckLatencyMs() + extraDelayMs;
        scheduler.schedule(task, delay, TimeUnit.MILLISECONDS);
    }

    private void receiveDelay() {
        // inbound processing delay is folded into the scheduled ack latency
    }

    private BigDecimal quotePrice() {
        BigDecimal multiplier = BigDecimal.ONE.add(
                config.getPriceOffsetBps().divide(new BigDecimal("10000"), 8, RoundingMode.HALF_UP));
        return config.getBasePrice().multiply(multiplier).setScale(4, RoundingMode.HALF_UP);
    }

    private boolean roll(BigDecimal probability) {
        return random.nextDouble() < probability.doubleValue();
    }

    private double randomInRange(double low, double high) {
        return low + (high - low) * random.nextDouble();
    }

    private enum State {
        WORKING,
        PARTIALLY_FILLED,
        FILLED,
        CANCELED,
        REJECTED
    }

    private static final class SimOrder {
        String clOrdId;
        String symbol;
        char side;
        char orderType;
        BigDecimal qty;
        BigDecimal price;
        BigDecimal cumQty = BigDecimal.ZERO;
        BigDecimal leavesQty = BigDecimal.ZERO;
        BigDecimal notional = BigDecimal.ZERO;
        State state = State.WORKING;
        boolean acked;
        boolean partialDone;

        BigDecimal avgPx() {
            return cumQty.signum() == 0 ? BigDecimal.ZERO
                    : notional.divide(cumQty, 6, RoundingMode.HALF_UP);
        }
    }

    public static class VenueStats {
        public final AtomicLong ordersSeen = new AtomicLong();
        public final AtomicLong filled = new AtomicLong();
        public final AtomicLong rejected = new AtomicLong();
        public final AtomicLong canceled = new AtomicLong();
        public final AtomicLong working = new AtomicLong();
    }
}
