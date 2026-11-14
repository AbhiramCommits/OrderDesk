package com.orderdesk.service.config;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "orderdesk")
public class OrderDeskProperties {

    private String dataDir = "./data";
    private final Fix fix = new Fix();
    private final Risk risk = new Risk();
    private final Router router = new Router();
    private final Recovery recovery = new Recovery();
    private final Venues venues = new Venues();

    public String getDataDir() {
        return dataDir;
    }

    public void setDataDir(String dataDir) {
        this.dataDir = dataDir;
    }

    public Fix getFix() {
        return fix;
    }

    public Risk getRisk() {
        return risk;
    }

    public Router getRouter() {
        return router;
    }

    public Recovery getRecovery() {
        return recovery;
    }

    public Venues getVenues() {
        return venues;
    }

    public static class Fix {
        private boolean enabled = true;
        private int acceptorPort = 9876;
        private List<String> clientSessions = new ArrayList<>(List.of("CLIENT1", "CLIENT2"));
        private List<Venue> venues = defaultVenues();
        private boolean logMessages = true;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public int getAcceptorPort() {
            return acceptorPort;
        }

        public void setAcceptorPort(int acceptorPort) {
            this.acceptorPort = acceptorPort;
        }

        public List<String> getClientSessions() {
            return clientSessions;
        }

        public void setClientSessions(List<String> clientSessions) {
            this.clientSessions = clientSessions;
        }

        public List<Venue> getVenues() {
            return venues;
        }

        public void setVenues(List<Venue> venues) {
            this.venues = venues;
        }

        public boolean isLogMessages() {
            return logMessages;
        }

        public void setLogMessages(boolean logMessages) {
            this.logMessages = logMessages;
        }
    }

    public static class Venue {
        private String id;
        private String host = "localhost";
        private int port;
        private BigDecimal basePrice = new BigDecimal("100.00");
        private BigDecimal priceOffsetBps = BigDecimal.ZERO;
        private long latencyMicros = 15_000;
        private BigDecimal rejectRate = new BigDecimal("0.02");
        private BigDecimal capacity = new BigDecimal("400");

        public String getId() {
            return id;
        }

        public void setId(String id) {
            this.id = id;
        }

        public String getHost() {
            return host;
        }

        public void setHost(String host) {
            this.host = host;
        }

        public int getPort() {
            return port;
        }

        public void setPort(int port) {
            this.port = port;
        }

        public BigDecimal getBasePrice() {
            return basePrice;
        }

        public void setBasePrice(BigDecimal basePrice) {
            this.basePrice = basePrice;
        }

        public BigDecimal getPriceOffsetBps() {
            return priceOffsetBps;
        }

        public void setPriceOffsetBps(BigDecimal priceOffsetBps) {
            this.priceOffsetBps = priceOffsetBps;
        }

        public long getLatencyMicros() {
            return latencyMicros;
        }

        public void setLatencyMicros(long latencyMicros) {
            this.latencyMicros = latencyMicros;
        }

        public BigDecimal getRejectRate() {
            return rejectRate;
        }

        public void setRejectRate(BigDecimal rejectRate) {
            this.rejectRate = rejectRate;
        }

        public BigDecimal getCapacity() {
            return capacity;
        }

        public void setCapacity(BigDecimal capacity) {
            this.capacity = capacity;
        }
    }

    public static class Risk {
        private BigDecimal defaultReferencePrice = new BigDecimal("100.00");
        private String referencePrices = "";
        private int duplicateWindowSeconds = 5;
        private boolean killSwitch = false;

        public BigDecimal getDefaultReferencePrice() {
            return defaultReferencePrice;
        }

        public void setDefaultReferencePrice(BigDecimal defaultReferencePrice) {
            this.defaultReferencePrice = defaultReferencePrice;
        }

        public String getReferencePrices() {
            return referencePrices;
        }

        public void setReferencePrices(String referencePrices) {
            this.referencePrices = referencePrices;
        }

        public int getDuplicateWindowSeconds() {
            return duplicateWindowSeconds;
        }

        public void setDuplicateWindowSeconds(int duplicateWindowSeconds) {
            this.duplicateWindowSeconds = duplicateWindowSeconds;
        }

        public boolean isKillSwitch() {
            return killSwitch;
        }

        public void setKillSwitch(boolean killSwitch) {
            this.killSwitch = killSwitch;
        }
    }

    public static class Router {
        private String strategy = "BEST_PRICE";
        private int maxChildOrders = 3;

        public String getStrategy() {
            return strategy;
        }

        public void setStrategy(String strategy) {
            this.strategy = strategy;
        }

        public int getMaxChildOrders() {
            return maxChildOrders;
        }

        public void setMaxChildOrders(int maxChildOrders) {
            this.maxChildOrders = maxChildOrders;
        }
    }

    public static class Recovery {
        private long pendingTimeoutSeconds = 60;

        public long getPendingTimeoutSeconds() {
            return pendingTimeoutSeconds;
        }

        public void setPendingTimeoutSeconds(long pendingTimeoutSeconds) {
            this.pendingTimeoutSeconds = pendingTimeoutSeconds;
        }
    }

    public static class Venues {
        private String mode = "fix";

        public String getMode() {
            return mode;
        }

        public void setMode(String mode) {
            this.mode = mode;
        }
    }

    private static List<Venue> defaultVenues() {
        List<Venue> list = new ArrayList<>();
        int[] ports = {9901, 9902, 9903};
        String[] ids = {"VENUE-A", "VENUE-B", "VENUE-C"};
        String[] offsets = {"0", "3", "-2"};
        String[] latencies = {"12000", "6000", "25000"};
        String[] caps = {"400", "300", "200"};
        for (int i = 0; i < ids.length; i++) {
            Venue v = new Venue();
            v.setId(ids[i]);
            v.setPort(ports[i]);
            v.setPriceOffsetBps(new BigDecimal(offsets[i]));
            v.setLatencyMicros(Long.parseLong(latencies[i]));
            v.setCapacity(new BigDecimal(caps[i]));
            list.add(v);
        }
        return list;
    }
}
