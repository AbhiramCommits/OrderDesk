package com.orderdesk.service.fix;

import java.nio.file.Path;
import java.util.List;

import com.orderdesk.service.config.OrderDeskProperties;
import quickfix.ConfigError;
import quickfix.Dictionary;
import quickfix.SessionID;
import quickfix.SessionSettings;

/** Builds QuickFIX/J settings from Spring configuration; stores live under the data dir. */
public final class FixSettingsFactory {

    private FixSettingsFactory() {
    }

    public static SessionSettings acceptor(OrderDeskProperties properties) throws ConfigError {
        SessionSettings settings = new SessionSettings();
        Path data = Path.of(properties.getDataDir()).toAbsolutePath();
        for (String client : properties.getFix().getClientSessions()) {
            SessionID sid = new SessionID("FIX.4.4", "ORDERDESK", client);
            Dictionary session = dictionary();
            session.setString("ConnectionType", "acceptor");
            session.setString("StartTime", "00:00:00");
            session.setString("EndTime", "00:00:00");
            session.setString("HeartBtInt", "30");
            session.setString("SocketAcceptPort", String.valueOf(properties.getFix().getAcceptorPort()));
            session.setString("SocketAcceptHost", "0.0.0.0");
            session.setString("FileStorePath", data.resolve("fix/acceptor/" + client).toString());
            session.setString("FileLogPath", data.resolve("fix/logs/acceptor/" + client).toString());
            session.setString("ResetOnLogon", "N");
            session.setString("ResetOnLogout", "N");
            session.setString("ResetOnDisconnect", "N");
            session.setString("PersistMessages", "Y");
            session.setString("AllowUnknownMsgFields", "Y");
            settings.set(sid, session);
        }
        return settings;
    }

    public static SessionSettings initiators(OrderDeskProperties properties) throws ConfigError {
        SessionSettings settings = new SessionSettings();
        Path data = Path.of(properties.getDataDir()).toAbsolutePath();
        List<OrderDeskProperties.Venue> venues = properties.getFix().getVenues();
        for (OrderDeskProperties.Venue venue : venues) {
            SessionID sid = new SessionID("FIX.4.4", "ORDERDESK", venue.getId());
            Dictionary session = dictionary();
            session.setString("ConnectionType", "initiator");
            session.setString("StartTime", "00:00:00");
            session.setString("EndTime", "00:00:00");
            session.setString("HeartBtInt", "30");
            session.setString("ReconnectInterval", "5");
            session.setString("SocketConnectHost", venue.getHost());
            session.setString("SocketConnectPort", String.valueOf(venue.getPort()));
            session.setString("FileStorePath", data.resolve("fix/initiator/" + venue.getId()).toString());
            session.setString("FileLogPath", data.resolve("fix/logs/initiator/" + venue.getId()).toString());
            session.setString("ResetOnLogon", "N");
            session.setString("ResetOnLogout", "N");
            session.setString("ResetOnDisconnect", "N");
            session.setString("PersistMessages", "Y");
            session.setString("AllowUnknownMsgFields", "Y");
            settings.set(sid, session);
        }
        return settings;
    }

    private static Dictionary dictionary() {
        return new Dictionary("FIX44.xml");
    }
}
