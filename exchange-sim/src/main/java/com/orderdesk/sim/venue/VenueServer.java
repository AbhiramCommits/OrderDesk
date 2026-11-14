package com.orderdesk.sim.venue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.orderdesk.sim.config.VenueConfig;
import com.orderdesk.sim.config.VenueConfigLoader;
import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import quickfix.DefaultMessageFactory;
import quickfix.Dictionary;
import quickfix.FileStoreFactory;
import quickfix.ScreenLogFactory;
import quickfix.SessionID;
import quickfix.SessionSettings;
import quickfix.ThreadedSocketAcceptor;

/** Starts one FIX 4.4 acceptor per configured venue. */
@Component
public class VenueServer {

    private static final Logger log = LoggerFactory.getLogger(VenueServer.class);

    private final VenueConfigLoader configLoader;
    private final String dataDir;
    private final boolean logMessages;
    private final Map<String, ThreadedSocketAcceptor> acceptors = new LinkedHashMap<>();
    private final Map<String, VenueApplication> applications = new LinkedHashMap<>();
    private final Map<String, VenueApplication.VenueStats> stats = new LinkedHashMap<>();

    public VenueServer(VenueConfigLoader configLoader,
                       @Value("${orderdesk.sim.data-dir:./data/sim}") String dataDir) {
        this.configLoader = configLoader;
        this.dataDir = dataDir;
        this.logMessages = !"false".equalsIgnoreCase(
                System.getenv().getOrDefault("ORDERDESK_SIM_LOG_MESSAGES", "true"));
    }

    @EventListener(ApplicationReadyEvent.class)
    public void start() {
        Path data = Path.of(dataDir).toAbsolutePath();
        for (VenueConfig config : configLoader.venues()) {
            try {
                VenueApplication.VenueStats venueStats = new VenueApplication.VenueStats();
                VenueApplication application = new VenueApplication(config, venueStats);
                SessionSettings settings = new SessionSettings();
                SessionID sid = new SessionID("FIX.4.4", config.getId(), "ORDERDESK");
                Dictionary session = new Dictionary("FIX44.xml");
                session.setString("ConnectionType", "acceptor");
                session.setString("StartTime", "00:00:00");
                session.setString("EndTime", "00:00:00");
                session.setString("HeartBtInt", "30");
                session.setString("SocketAcceptPort", String.valueOf(config.getPort()));
                session.setString("SocketAcceptHost", "0.0.0.0");
                session.setString("FileStorePath", data.resolve("fix/" + config.getId()).toString());
                session.setString("FileLogPath", data.resolve("fix/logs/" + config.getId()).toString());
                session.setString("ResetOnLogon", "N");
                session.setString("PersistMessages", "Y");
                session.setString("AllowUnknownMsgFields", "Y");
                settings.set(sid, session);

                ThreadedSocketAcceptor acceptor = new ThreadedSocketAcceptor(application,
                        new FileStoreFactory(settings), settings,
                        new ScreenLogFactory(logMessages, logMessages, logMessages, false),
                        new DefaultMessageFactory());
                acceptor.start();
                acceptors.put(config.getId(), acceptor);
                applications.put(config.getId(), application);
                stats.put(config.getId(), venueStats);
                log.info("simulated venue {} listening on port {} (latency={}ms rejectRate={} fillProb={} offset={}bps)",
                        config.getId(), config.getPort(), config.getAckLatencyMs(), config.getRejectRate(),
                        config.getFillProbability(), config.getPriceOffsetBps());
            } catch (Exception e) {
                log.error("could not start venue {}", config.getId(), e);
            }
        }
    }

    @PreDestroy
    public void stop() {
        acceptors.values().forEach(acceptor -> acceptor.stop(true));
        applications.values().forEach(VenueApplication::shutdown);
    }

    public List<VenueView> views() {
        List<VenueView> result = new ArrayList<>();
        for (VenueConfig config : configLoader.venues()) {
            VenueApplication.VenueStats stat = stats.get(config.getId());
            result.add(new VenueView(config, stat));
        }
        return result;
    }

    public record VenueView(String id, int port, String basePrice, String priceOffsetBps, long ackLatencyMs,
                            String fillProbability, String rejectRate, long ordersSeen, long filled,
                            long rejected, long canceled, long working) {
        VenueView(VenueConfig config, VenueApplication.VenueStats stat) {
            this(config.getId(), config.getPort(), config.getBasePrice().toPlainString(),
                    config.getPriceOffsetBps().toPlainString(), config.getAckLatencyMs(),
                    config.getFillProbability().toPlainString(), config.getRejectRate().toPlainString(),
                    stat == null ? 0 : stat.ordersSeen.get(), stat == null ? 0 : stat.filled.get(),
                    stat == null ? 0 : stat.rejected.get(), stat == null ? 0 : stat.canceled.get(),
                    stat == null ? 0 : stat.working.get());
        }
    }
}
