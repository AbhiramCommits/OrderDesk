package com.orderdesk.bench;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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

import java.time.LocalDateTime;

/**
 * Drives a configurable order rate through the real FIX gateway against
 * exchange-sim, then writes results/benchmark.json and results/benchmark.md.
 */
public final class BenchmarkApplication {

    public static void main(String[] args) throws Exception {
        Config config = Config.parse(args);
        System.out.printf("OrderDesk benchmark: rates=%s duration=%ss api=%s sim=%s%n",
                config.rates, config.durationSeconds, config.apiBase, config.simBase);

        ObjectMapper mapper = new ObjectMapper();
        waitForService(config);
        waitForVenues(config, mapper);
        String activeStrategy = routerState(config, mapper).path("strategy").asText("BEST_PRICE");

        List<RunResult> runs = new ArrayList<>();
        List<ComparisonResult> comparisons = new ArrayList<>();

        try (BenchFixClient client = new BenchFixClient(config.host, config.port)) {
            client.warmup();
            for (int rate : config.rates) {
                System.out.printf("run: target %d orders/sec for %ds%n", rate, config.durationSeconds);
                runs.add(runOnce(config, client, rate, config.durationSeconds, activeStrategy, mapper));
            }
            if (config.comparison) {
                for (String strategy : List.of("BEST_PRICE", "LATENCY_WEIGHTED")) {
                    selectStrategy(config, strategy);
                    Thread.sleep(300);
                    System.out.printf("routing comparison: %s at 50 orders/sec for 10s%n", strategy);
                    comparisons.add(comparisonRun(config, client, strategy, 50, 10, mapper));
                }
                selectStrategy(config, activeStrategy);
            }
        }

        Report report = new Report(Instant.now().toString(), activeStrategy, config.recoveryMs,
                config.recoveryOrdersRestored, config.recoveryPositionsRestored, config.recoveryPassMs, runs,
                comparisons);
        Files.createDirectories(config.outputDir);
        mapper.writerWithDefaultPrettyPrinter().writeValue(config.outputDir.resolve("benchmark.json").toFile(),
                report);
        Files.writeString(config.outputDir.resolve("benchmark.md"), markdown(report));
        System.out.println("wrote " + config.outputDir.resolve("benchmark.json"));
        System.out.println("wrote " + config.outputDir.resolve("benchmark.md"));
    }

    private static RunResult runOnce(Config config, BenchFixClient client, int rate, int seconds,
                                     String strategy, ObjectMapper mapper) throws Exception {
        Map<String, Long> venuesBefore = venueFills(config, mapper);
        Map<String, Long> venueRejectsBefore = venueRejects(config, mapper);
        client.beginRun();
        int total = rate * seconds;
        long intervalNanos = 1_000_000_000L / Math.max(1, rate);
        long sendStart = System.nanoTime();
        for (int i = 0; i < total; i++) {
            long target = sendStart + i * intervalNanos;
            sleepUntil(target);
            String orderId = client.nextOrderId();
            BigDecimal price = new BigDecimal("100.00")
                    .subtract(new BigDecimal(i % 100_000).multiply(new BigDecimal("0.000001")));
            client.sendSell(orderId, config.account, "AAPL", new BigDecimal("100"), price);
        }
        long sendElapsedNanos = System.nanoTime() - sendStart;

        long drainDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(25);
        while (client.pendingAcks() > 0 && System.nanoTime() < drainDeadline) {
            Thread.sleep(50);
        }
        long totalElapsedNanos = System.nanoTime() - sendStart;

        ClientSnapshot snapshot = client.snapshot();
        Map<String, Long> venuesAfter = venueFills(config, mapper);
        Map<String, Long> venueRejectsAfter = venueRejects(config, mapper);

        Map<String, Long> venueDeltas = delta(venuesBefore, venuesAfter);
        Map<String, Long> venueRejectDeltas = delta(venueRejectsBefore, venueRejectsAfter);

        JsonNode server = httpJson(config.apiBase + "/api/metrics/summary", mapper);
        JsonNode ack = server.path("ackLatency");

        double sentPerSec = snapshot.sent() / (sendElapsedNanos / 1_000_000_000.0);
        double acksPerSec = snapshot.acked() / (totalElapsedNanos / 1_000_000_000.0);

        return new RunResult(rate, seconds, snapshot.sent(), snapshot.acked(), snapshot.filled(),
                snapshot.rejectsByReason(), latency(snapshot.latenciesNanos()),
                new ServerLatency(ack.path("count").asLong(), ack.path("p50Ms").asDouble(),
                        ack.path("p95Ms").asDouble(), ack.path("p99Ms").asDouble(),
                        ack.path("maxMs").asDouble(), ack.path("meanMs").asDouble()),
                round(sentPerSec), round(acksPerSec),
                snapshot.sent() == 0 ? 0 : round(100.0 * snapshot.filled() / snapshot.sent()),
                venueDeltas, venueRejectDeltas, strategy);
    }

    private static ComparisonResult comparisonRun(Config config, BenchFixClient client, String strategy,
                                                  int rate, int seconds, ObjectMapper mapper) throws Exception {
        Map<String, Long> before = venueFills(config, mapper);
        client.beginRun();
        int total = rate * seconds;
        long intervalNanos = 1_000_000_000L / Math.max(1, rate);
        long start = System.nanoTime();
        for (int i = 0; i < total; i++) {
            sleepUntil(start + i * intervalNanos);
            String orderId = client.nextOrderId();
            BigDecimal price = new BigDecimal("100.00")
                    .subtract(new BigDecimal(i % 50_000).multiply(new BigDecimal("0.000001")));
            client.sendSell(orderId, config.account, "AAPL", new BigDecimal("100"), price);
        }
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (client.pendingAcks() > 0 && System.nanoTime() < deadline) {
            Thread.sleep(50);
        }
        ClientSnapshot snapshot = client.snapshot();
        Map<String, Long> after = venueFills(config, mapper);
        return new ComparisonResult(strategy, rate, seconds, snapshot.sent(), snapshot.filled(),
                delta(before, after), snapshot.rejectsByReason());
    }

    private static Latency latency(List<Long> nanos) {
        if (nanos.isEmpty()) {
            return new Latency(0, 0, 0, 0, 0, 0);
        }
        List<Long> sorted = nanos.stream().sorted().toList();
        double mean = sorted.stream().mapToLong(Long::longValue).average().orElse(0) / 1_000_000.0;
        return new Latency(round(percentile(sorted, 0.50)), round(percentile(sorted, 0.95)),
                round(percentile(sorted, 0.99)), round(sorted.get(sorted.size() - 1) / 1_000_000.0),
                round(mean), sorted.size());
    }

    private static double percentile(List<Long> sorted, double p) {
        int index = (int) Math.ceil(p * (sorted.size() - 1));
        return sorted.get(Math.min(sorted.size() - 1, Math.max(0, index))) / 1_000_000.0;
    }

    private static Map<String, Long> delta(Map<String, Long> before, Map<String, Long> after) {
        Map<String, Long> result = new LinkedHashMap<>();
        after.forEach((venue, value) -> {
            long previous = before.getOrDefault(venue, 0L);
            if (value - previous > 0) {
                result.put(venue, value - previous);
            }
        });
        return result;
    }

    private static Map<String, Long> venueFills(Config config, ObjectMapper mapper) throws Exception {
        return venueCounter(config, mapper, "filled");
    }

    private static Map<String, Long> venueRejects(Config config, ObjectMapper mapper) throws Exception {
        return venueCounter(config, mapper, "rejected");
    }

    private static Map<String, Long> venueCounter(Config config, ObjectMapper mapper, String field)
            throws Exception {
        JsonNode venues = httpJson(config.simBase + "/api/venues", mapper);
        Map<String, Long> result = new LinkedHashMap<>();
        for (JsonNode venue : venues) {
            result.put(venue.path("id").asText(), venue.path(field).asLong());
        }
        return result;
    }

    private static JsonNode routerState(Config config, ObjectMapper mapper) throws Exception {
        return httpJson(config.apiBase + "/api/router", mapper);
    }

    private static void selectStrategy(Config config, String strategy) throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        HttpRequest request = HttpRequest.newBuilder(URI.create(config.apiBase + "/api/router/strategy"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        mapper.writeValueAsString(Map.of("strategy", strategy))))
                .timeout(Duration.ofSeconds(5)).build();
        HttpResponse<String> response = HttpClient.newHttpClient().send(request,
                HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() / 100 != 2) {
            throw new IllegalStateException("could not select strategy: " + response.body());
        }
    }

    private static void waitForService(Config config) throws Exception {
        long deadline = System.currentTimeMillis() + 60_000;
        while (System.currentTimeMillis() < deadline) {
            try {
                HttpResponse<String> response = HttpClient.newHttpClient().send(
                        HttpRequest.newBuilder(URI.create(config.apiBase + "/api/health")).GET()
                                .timeout(Duration.ofSeconds(2)).build(),
                        HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() == 200) {
                    return;
                }
            } catch (Exception ignored) {
                // service still starting
            }
            Thread.sleep(500);
        }
        throw new IllegalStateException("order-service not reachable at " + config.apiBase);
    }

    private static void waitForVenues(Config config, ObjectMapper mapper) throws Exception {
        long deadline = System.currentTimeMillis() + 30_000;
        while (System.currentTimeMillis() < deadline) {
            try {
                JsonNode venues = httpJson(config.apiBase + "/api/venues", mapper);
                boolean allUp = venues.size() > 0;
                for (JsonNode venue : venues) {
                    allUp = allUp && venue.path("sessionUp").asBoolean();
                }
                if (allUp) {
                    return;
                }
            } catch (Exception ignored) {
                // still starting
            }
            Thread.sleep(250);
        }
        throw new IllegalStateException("FIX venue sessions did not come up");
    }

    private static JsonNode httpJson(String url, ObjectMapper mapper) throws Exception {
        HttpResponse<String> response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(url)).GET().timeout(Duration.ofSeconds(5)).build(),
                HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) {
            throw new IllegalStateException(url + " returned " + response.statusCode());
        }
        return mapper.readTree(response.body());
    }

    private static void sleepUntil(long targetNanos) {
        long remaining = targetNanos - System.nanoTime();
        if (remaining > 0) {
            java.util.concurrent.locks.LockSupport.parkNanos(remaining);
        }
    }

    private static double round(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private static String markdown(Report report) {
        StringBuilder md = new StringBuilder();
        md.append("# OrderDesk Benchmark\n\n");
        md.append("Generated: ").append(report.generatedAt).append("\n\n");
        md.append("Routing strategy: **").append(report.strategy).append("**\n\n");
        md.append("Restart recovery: **").append(report.recoveryMs).append(" ms** to readiness, ")
                .append(report.recoveryPassMs).append(" ms recovery pass, ")
                .append(report.recoveryOrdersRestored).append(" orders and ")
                .append(report.recoveryPositionsRestored).append(" positions restored ")
                .append("(measured by stopping the service and timing the restart)\n\n");

        md.append("## Order flow runs\n\n");
        md.append("| Target (orders/s) | Sent | Acks | Fills | Fill rate | Rejects | p50 ms | p95 ms | p99 ms | Max ms | Achieved sent/s | Achieved acks/s |\n");
        md.append("|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|\n");
        for (RunResult run : report.runs) {
            md.append(String.format("| %d | %d | %d | %d | %.2f%% | %d | %.2f | %.2f | %.2f | %.2f | %.2f | %.2f |%n",
                    run.targetRate, run.ordersSent, run.acksReceived, run.fills, run.fillRate,
                    totalRejects(run.rejectsByReason), run.ackLatencyMs.p50, run.ackLatencyMs.p95,
                    run.ackLatencyMs.p99, run.ackLatencyMs.max, run.achievedOrdersPerSec,
                    run.achievedAcksPerSec));
        }

        md.append("\n## Server-side ack latency (Micrometer `orderdesk.ack.latency`)\n\n");
        md.append("| Target (orders/s) | Count | p50 ms | p95 ms | p99 ms | Max ms | Mean ms |\n");
        md.append("|---:|---:|---:|---:|---:|---:|---:|\n");
        for (RunResult run : report.runs) {
            md.append(String.format("| %d | %d | %.2f | %.2f | %.2f | %.2f | %.2f |%n", run.targetRate,
                    run.serverAckLatency.count, run.serverAckLatency.p50Ms, run.serverAckLatency.p95Ms,
                    run.serverAckLatency.p99Ms, run.serverAckLatency.maxMs, run.serverAckLatency.meanMs));
        }

        md.append("\n## Rejections by reason\n\n");
        for (RunResult run : report.runs) {
            md.append("- ").append(run.targetRate).append(" orders/s: ")
                    .append(run.rejectsByReason.isEmpty() ? "none" : run.rejectsByReason).append("\n");
        }

        md.append("\n## Fill distribution by venue\n\n");
        md.append("| Target (orders/s) | Venue | Fills | Venue rejects |\n");
        md.append("|---:|---|---:|---:|\n");
        for (RunResult run : report.runs) {
            if (run.venueFills.isEmpty()) {
                md.append("| ").append(run.targetRate).append(" | — | 0 | 0 |\n");
            }
            run.venueFills.forEach((venue, fills) -> md.append(String.format("| %d | %s | %d | %d |%n",
                    run.targetRate, venue, fills, run.venueRejects.getOrDefault(venue, 0L))));
        }

        md.append("\n## Routing strategy comparison (50 orders/s, 10s each)\n\n");
        md.append("| Strategy | Sent | Fills | Fill rate | Venue fills | Rejects |\n");
        md.append("|---|---:|---:|---:|---|---:|\n");
        for (ComparisonResult comparison : report.routingComparisons) {
            md.append(String.format("| %s | %d | %d | %.2f%% | %s | %d |%n", comparison.strategy,
                    comparison.ordersSent, comparison.fills,
                    comparison.ordersSent == 0 ? 0 : 100.0 * comparison.fills / comparison.ordersSent,
                    comparison.venueFills, totalRejects(comparison.rejectsByReason)));
        }

        md.append("\nAck latency is measured from the inbound FIX receive to the outbound ExecutionReport send.\n");
        return md.toString();
    }

    private static long totalRejects(Map<String, Long> rejects) {
        return rejects.values().stream().mapToLong(Long::longValue).sum();
    }

    private record Config(List<Integer> rates, int durationSeconds, String host, int port, String apiBase,
                          String simBase, String account, long recoveryMs, int recoveryOrdersRestored,
                          int recoveryPositionsRestored, long recoveryPassMs, boolean comparison,
                          Path outputDir) {

        static Config parse(String[] args) {
            Map<String, String> values = new LinkedHashMap<>();
            for (String arg : args) {
                int eq = arg.indexOf('=');
                if (eq > 0) {
                    values.put(arg.substring(0, eq).replaceFirst("^--", ""), arg.substring(eq + 1));
                }
            }
            List<Integer> rates = Arrays.stream(values.getOrDefault("rates", "100,500,2000").split(","))
                    .map(String::trim).filter(value -> !value.isEmpty()).map(Integer::parseInt).toList();
            return new Config(rates,
                    Integer.parseInt(values.getOrDefault("duration", "60")),
                    values.getOrDefault("host", "localhost"),
                    Integer.parseInt(values.getOrDefault("port", "9876")),
                    values.getOrDefault("api", "http://localhost:8080"),
                    values.getOrDefault("sim-api", "http://localhost:8090"),
                    values.getOrDefault("account", "BENCH"),
                    Long.parseLong(values.getOrDefault("recovery-ms", "0")),
                    Integer.parseInt(values.getOrDefault("recovery-orders", "0")),
                    Integer.parseInt(values.getOrDefault("recovery-positions", "0")),
                    Long.parseLong(values.getOrDefault("recovery-pass-ms", "0")),
                    Boolean.parseBoolean(values.getOrDefault("comparison", "true")),
                    Path.of(values.getOrDefault("output", "results")));
        }
    }

    public record Latency(double p50, double p95, double p99, double max, double mean, long count) {
    }

    public record ServerLatency(long count, double p50Ms, double p95Ms, double p99Ms, double maxMs,
                                double meanMs) {
    }

    public record RunResult(int targetRate, int durationSeconds, long ordersSent, long acksReceived,
                            long fills, Map<String, Long> rejectsByReason, Latency ackLatencyMs,
                            ServerLatency serverAckLatency, double achievedOrdersPerSec,
                            double achievedAcksPerSec, double fillRate, Map<String, Long> venueFills,
                            Map<String, Long> venueRejects, String strategy) {
    }

    public record ComparisonResult(String strategy, int targetRate, int durationSeconds, long ordersSent,
                                   long fills, Map<String, Long> venueFills,
                                   Map<String, Long> rejectsByReason) {
    }

    public record Report(String generatedAt, String strategy, long recoveryMs,
                         int recoveryOrdersRestored, int recoveryPositionsRestored, long recoveryPassMs,
                         List<RunResult> runs, List<ComparisonResult> routingComparisons) {
    }

    private record ClientSnapshot(long sent, long acked, long filled, Map<String, Long> rejectsByReason,
                                  List<Long> latenciesNanos) {
    }

    /** FIX initiator that paces outbound orders and records client-side ack latency. */
    private static final class BenchFixClient implements Application, AutoCloseable {

        private final SessionID sessionId;
        private final SocketInitiator initiator;
        private final CountDownLatch loggedOn = new CountDownLatch(1);
        private final Map<String, Tracker> trackers = new ConcurrentHashMap<>();
        private static final String RUN_TAG = java.util.UUID.randomUUID().toString()
                .substring(0, 4).toUpperCase();
        private final AtomicLong runCounter = new AtomicLong();
        private final AtomicLong orderCounter = new AtomicLong();
        private volatile long runId;
        private volatile long runStartNanos;

        BenchFixClient(String host, int port) throws Exception {
            this.sessionId = new SessionID("FIX.4.4", "CLIENT1", "ORDERDESK");
            Path store = Files.createTempDirectory("orderdesk-bench-fix");
            SessionSettings settings = new SessionSettings();
            Dictionary session = new Dictionary("FIX44.xml");
            session.setString("ConnectionType", "initiator");
            session.setString("StartTime", "00:00:00");
            session.setString("EndTime", "00:00:00");
            session.setString("HeartBtInt", "30");
            session.setString("ReconnectInterval", "2");
            session.setString("SocketConnectHost", host);
            session.setString("SocketConnectPort", String.valueOf(port));
            session.setString("FileStorePath", store.toString());
            session.setString("ResetOnLogon", "Y");
            session.setString("PersistMessages", "Y");
            session.setString("AllowUnknownMsgFields", "Y");
            settings.set(sessionId, session);
            initiator = new SocketInitiator(this, new FileStoreFactory(settings), settings,
                    new ScreenLogFactory(false, false, false), new DefaultMessageFactory());
            initiator.start();
            if (!loggedOn.await(20, TimeUnit.SECONDS)) {
                throw new IllegalStateException("benchmark FIX client could not log on");
            }
            System.out.println("benchmark FIX session logged on");
        }

        void warmup() throws Exception {
            beginRun();
            for (int i = 0; i < 50; i++) {
                sendSell("B" + RUN_TAG + "-W-" + i, "BENCH", "AAPL", new BigDecimal("10"),
                        new BigDecimal("100.00"));
                Thread.sleep(5);
            }
            Thread.sleep(500);
        }

        void beginRun() {
            runId = runCounter.incrementAndGet();
            trackers.clear();
            orderCounter.set(0);
            runStartNanos = System.nanoTime();
        }

        String nextOrderId() {
            return "B" + RUN_TAG + "-" + runId + "-" + orderCounter.incrementAndGet();
        }

        void sendSell(String clientOrderId, String account, String symbol, BigDecimal qty, BigDecimal price)
                throws Exception {
            NewOrderSingle order = new NewOrderSingle(new ClOrdID(clientOrderId),
                    new quickfix.field.Side(quickfix.field.Side.SELL),
                    new TransactTime(LocalDateTime.now()), new OrdType(OrdType.LIMIT));
            order.set(new Symbol(symbol));
            order.set(new OrderQty(qty.doubleValue()));
            order.set(new Price(price.doubleValue()));
            order.set(new TimeInForce(TimeInForce.DAY));
            order.set(new quickfix.field.Account(account));
            Tracker tracker = new Tracker(System.nanoTime());
            trackers.put(clientOrderId, tracker);
            if (!Session.sendToTarget(order, sessionId)) {
                trackers.remove(clientOrderId);
            }
        }

        long pendingAcks() {
            long now = System.nanoTime();
            return trackers.values().stream()
                    .filter(tracker -> !tracker.acked && now - tracker.sentNanos < TimeUnit.SECONDS.toNanos(25))
                    .count();
        }

        ClientSnapshot snapshot() {
            long acked = trackers.values().stream().filter(tracker -> tracker.acked).count();
            long filled = trackers.values().stream().filter(tracker -> tracker.filled).count();
            Map<String, Long> rejects = new ConcurrentHashMap<>();
            trackers.values().forEach(tracker -> {
                if (tracker.rejectReason != null) {
                    rejects.merge(tracker.rejectReason, 1L, Long::sum);
                }
            });
            List<Long> latencies = trackers.values().stream().filter(tracker -> tracker.acked)
                    .map(tracker -> tracker.firstReportNanos - tracker.sentNanos).toList();
            return new ClientSnapshot(trackers.size(), acked, filled, rejects, latencies);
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
            if (!(message instanceof quickfix.fix44.ExecutionReport report)) {
                return;
            }
            try {
                String clOrdId = report.getString(ClOrdID.FIELD);
                Tracker tracker = trackers.get(clOrdId);
                if (tracker == null) {
                    return;
                }
                long now = System.nanoTime();
                if (!tracker.acked) {
                    tracker.acked = true;
                    tracker.firstReportNanos = now;
                }
                char execType = report.getChar(quickfix.field.ExecType.FIELD);
                char ordStatus = report.getChar(quickfix.field.OrdStatus.FIELD);
                if (execType == quickfix.field.ExecType.FILL || ordStatus == quickfix.field.OrdStatus.FILLED) {
                    tracker.filled = true;
                }
                if (execType == quickfix.field.ExecType.REJECTED
                        || ordStatus == quickfix.field.OrdStatus.REJECTED) {
                    String text = report.isSetField(quickfix.field.Text.FIELD)
                            ? report.getString(quickfix.field.Text.FIELD) : "REJECT";
                    tracker.rejectReason = categorize(text);
                }
            } catch (Exception ignored) {
                // malformed report from the venue
            }
        }

        private static String categorize(String text) {
            if (text.contains("RISK_REJECT")) {
                int start = text.indexOf("RISK_REJECT") + "RISK_REJECT".length();
                int end = text.indexOf(':', start);
                String reason = end > start ? text.substring(start, end) : text;
                return "RISK:" + reason.trim();
            }
            if (text.contains("SIM_REJECT")) {
                return "VENUE:REJECT";
            }
            return "OTHER";
        }

        @Override
        public void close() {
            initiator.stop(true);
        }

        private static final class Tracker {
            final long sentNanos;
            volatile boolean acked;
            volatile boolean filled;
            volatile long firstReportNanos;
            volatile String rejectReason;

            Tracker(long sentNanos) {
                this.sentNanos = sentNanos;
            }
        }
    }
}
