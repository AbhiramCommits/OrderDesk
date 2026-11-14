package com.orderdesk.service.it;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import quickfix.Application;
import quickfix.DefaultMessageFactory;
import quickfix.Dictionary;
import quickfix.DoNotSend;
import quickfix.FieldNotFound;
import quickfix.FileStoreFactory;
import quickfix.IncorrectDataFormat;
import quickfix.IncorrectTagValue;
import quickfix.Message;
import quickfix.RejectLogon;
import quickfix.ScreenLogFactory;
import quickfix.Session;
import quickfix.SessionID;
import quickfix.SessionSettings;
import quickfix.SocketInitiator;
import quickfix.UnsupportedMessageType;
import quickfix.field.ClOrdID;
import quickfix.field.OrdType;
import quickfix.field.OrderQty;
import quickfix.field.Price;
import quickfix.field.Symbol;
import quickfix.field.TimeInForce;
import quickfix.field.TransactTime;
import quickfix.fix44.NewOrderSingle;

/** Minimal FIX 4.4 initiator used by integration tests to exercise the gateway. */
public class TestFixClient implements Application, AutoCloseable {

    private final SessionID sessionId;
    private final SocketInitiator initiator;
    private final CountDownLatch loggedOn = new CountDownLatch(1);
    private final BlockingQueue<quickfix.fix44.ExecutionReport> reports = new LinkedBlockingQueue<>();

    public TestFixClient(int port, String senderCompId) throws Exception {
        this.sessionId = new SessionID("FIX.4.4", senderCompId, "ORDERDESK");
        Path store = Files.createTempDirectory("orderdesk-fix-client");
        SessionSettings settings = new SessionSettings();
        Dictionary session = new Dictionary("FIX44.xml");
        session.setString("ConnectionType", "initiator");
        session.setString("StartTime", "00:00:00");
        session.setString("EndTime", "00:00:00");
        session.setString("HeartBtInt", "30");
        session.setString("ReconnectInterval", "1");
        session.setString("SocketConnectHost", "localhost");
        session.setString("SocketConnectPort", String.valueOf(port));
        session.setString("FileStorePath", store.toString());
        session.setString("ResetOnLogon", "Y");
        session.setString("PersistMessages", "Y");
        session.setString("AllowUnknownMsgFields", "Y");
        settings.set(sessionId, session);
        this.initiator = new SocketInitiator(this, new FileStoreFactory(settings), settings,
                new ScreenLogFactory(false, false, false), new DefaultMessageFactory());
        this.initiator.start();
        if (!loggedOn.await(15, TimeUnit.SECONDS)) {
            throw new IllegalStateException("FIX test client did not log on to port " + port);
        }
    }

    public void sendLimitOrder(String clientOrderId, String account, String symbol, char side,
                               BigDecimal qty, BigDecimal price) throws Exception {
        NewOrderSingle order = new NewOrderSingle(new ClOrdID(clientOrderId),
                new quickfix.field.Side(side), new TransactTime(LocalDateTime.now()), new OrdType(OrdType.LIMIT));
        order.set(new Symbol(symbol));
        order.set(new OrderQty(qty.doubleValue()));
        order.set(new Price(price.doubleValue()));
        order.set(new TimeInForce(TimeInForce.DAY));
        order.set(new quickfix.field.Account(account));
        if (!Session.sendToTarget(order, sessionId)) {
            throw new IllegalStateException("could not send order " + clientOrderId);
        }
    }

    public quickfix.fix44.ExecutionReport awaitReport(long timeoutMillis) throws InterruptedException {
        return reports.poll(timeoutMillis, TimeUnit.MILLISECONDS);
    }

    @Override
    public void onCreate(SessionID sessionId) {
    }

    @Override
    public void onLogon(SessionID sessionId) {
        loggedOn.countDown();
    }

    @Override
    public void onLogout(SessionID sessionId) {
    }

    @Override
    public void toAdmin(Message message, SessionID sessionId) {
    }

    @Override
    public void fromAdmin(Message message, SessionID sessionId)
            throws FieldNotFound, IncorrectDataFormat, IncorrectTagValue, RejectLogon {
    }

    @Override
    public void toApp(Message message, SessionID sessionId) throws DoNotSend {
    }

    @Override
    public void fromApp(Message message, SessionID sessionId)
            throws FieldNotFound, IncorrectDataFormat, IncorrectTagValue, UnsupportedMessageType {
        if (message instanceof quickfix.fix44.ExecutionReport report) {
            reports.add(report);
        }
    }

    @Override
    public void close() {
        initiator.stop(true);
    }
}
