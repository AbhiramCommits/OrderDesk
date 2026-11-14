package com.orderdesk.service.it;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.orderdesk.core.domain.ExecType;
import com.orderdesk.core.domain.ExecutionReport;
import com.orderdesk.core.domain.Order;
import com.orderdesk.core.domain.OrderRequest;
import com.orderdesk.core.domain.OrderState;
import com.orderdesk.core.domain.OrderType;
import com.orderdesk.core.domain.Side;
import com.orderdesk.core.domain.TimeInForce;
import com.orderdesk.service.OrderDeskApplication;
import com.orderdesk.service.order.FixSessionContext;
import com.orderdesk.service.order.OrderDispatcher;
import com.orderdesk.service.order.OrderService;
import com.orderdesk.service.persistence.ExecutionRepository;
import com.orderdesk.service.persistence.OrderRepository;
import com.orderdesk.service.persistence.PositionRepository;
import com.orderdesk.service.recovery.RecoveryService;
import com.orderdesk.service.risk.KillSwitchService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureObservability
@Testcontainers(disabledWithoutDocker = true)
class TradingFlowIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16")
            .withDatabaseName("orderdesk").withUsername("orderdesk").withPassword("orderdesk");

    static final Path SERVICE_DATA;

    static {
        try {
            SERVICE_DATA = Files.createTempDirectory("orderdesk-service-test");
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        EmbeddedVenues.start();
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("orderdesk.data-dir", SERVICE_DATA::toString);
        registry.add("orderdesk.fix.enabled", () -> "true");
        registry.add("orderdesk.fix.acceptor-port", () -> "19876");
        registry.add("orderdesk.fix.client-sessions[0]", () -> "CLIENT1");
        registry.add("orderdesk.fix.client-sessions[1]", () -> "CLIENT2");
        registry.add("orderdesk.risk.reference-prices", () -> "AAPL:100.00");
        registry.add("orderdesk.router.strategy", () -> "BEST_PRICE");
        registry.add("orderdesk.router.max-child-orders", () -> "3");
        registry.add("orderdesk.recovery.pending-timeout-seconds", () -> "1");
        registry.add("management.endpoints.web.exposure.include",
                () -> "health,info,prometheus,metrics");
        registry.add("logging.level.org.springframework.boot.autoconfigure", () -> "DEBUG");

        addVenue(registry, 0, "VENUE-A", 19901, "0", 2, "1.0", "100");
        addVenue(registry, 1, "VENUE-B", 19902, "0", 2, "0.0", "100");
        addVenue(registry, 2, "VENUE-C", 19903, "1", 3, "0.0", "100");
        addVenue(registry, 3, "VENUE-SLOW", 19904, "-100", 2, "0.0", "100");
    }

    private static void addVenue(DynamicPropertyRegistry registry, int index, String id, int port,
                                 String offsetBps, long latencyMicros, String rejectRate, String capacity) {
        String prefix = "orderdesk.fix.venues[" + index + "].";
        registry.add(prefix + "id", () -> id);
        registry.add(prefix + "host", () -> "localhost");
        registry.add(prefix + "port", () -> String.valueOf(port));
        registry.add(prefix + "base-price", () -> "100.00");
        registry.add(prefix + "price-offset-bps", () -> offsetBps);
        registry.add(prefix + "latency-micros", () -> String.valueOf(latencyMicros));
        registry.add(prefix + "reject-rate", () -> rejectRate);
        registry.add(prefix + "capacity", () -> capacity);
    }

    @LocalServerPort
    int port;

    @Autowired
    TestRestTemplate rest;

    @Autowired
    OrderService orderService;

    @Autowired
    OrderRepository orders;

    @Autowired
    ExecutionRepository executions;

    @Autowired
    PositionRepository positions;

    @Autowired
    KillSwitchService killSwitch;

    @Autowired
    OrderDispatcher dispatcher;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    Environment environment;

    @AfterAll
    static void stopVenues() {
        EmbeddedVenues.stop();
    }

    @BeforeEach
    void resetState() {
        jdbc.execute("TRUNCATE order_audit, executions, processed_fix_messages, positions, orders");
        jdbc.update("DELETE FROM risk_limits");
        limit("ACC-1", "250000", "2000", "1000", "300");
        limit("ACC-2", "500000", "5000", "2000", "300");
        limit("ACC-RISK", "5000", "1000", "1000", "300");
        limit("ACC-POS", "1000000", "1000", "1000", "300");
        limit("ACC-FAT", "1000000", "1000", "1000", "300");
        killSwitch.setGlobal(false);
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(dispatcher.venueStatus()).isNotEmpty()
                        .allMatch(OrderDispatcher.VenueStatus::sessionUp));
    }

    private void limit(String account, String notional, String position, String qty, String fatFinger) {
        jdbc.update("INSERT INTO risk_limits (account, symbol, max_order_notional, max_position_qty,"
                        + " max_order_qty, fat_finger_bps, enabled) VALUES (?, NULL, ?, ?, ?, ?, TRUE)",
                account, new BigDecimal(notional), new BigDecimal(position), new BigDecimal(qty),
                new BigDecimal(fatFinger));
    }

    private static OrderRequest request(String clientOrderId, String account, String qty, String price) {
        return new OrderRequest(clientOrderId, account, "AAPL", Side.BUY, OrderType.LIMIT, TimeInForce.DAY,
                new BigDecimal(qty), new BigDecimal(price));
    }

    @SuppressWarnings("unchecked")
    private String createViaRest(String clientOrderId, String account, String qty, String price) {
        Map<String, Object> body = Map.of(
                "clientOrderId", clientOrderId,
                "account", account,
                "symbol", "AAPL",
                "side", "BUY",
                "orderType", "LIMIT",
                "timeInForce", "DAY",
                "qty", new BigDecimal(qty),
                "limitPrice", new BigDecimal(price),
                "actor", "ui:trader");
        ResponseEntity<Map> response = rest.postForEntity("/api/orders", body, Map.class);
        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
        return (String) response.getBody().get("id");
    }

    private void awaitState(UUID orderId, OrderState expected) {
        await().atMost(Duration.ofSeconds(15)).pollInterval(Duration.ofMillis(30)).untilAsserted(() ->
                assertThat(orders.findById(orderId).orElseThrow().state()).isEqualTo(expected));
    }

    @Test
    void newOrderAcksPartiallyFillsAndFills() {
        String id = createViaRest("CO-HAPPY-1", "ACC-1", "100", "100.05");
        UUID orderId = UUID.fromString(id);
        awaitState(orderId, OrderState.FILLED);

        Order order = orders.findById(orderId).orElseThrow();
        assertThat(order.cumQty()).isEqualByComparingTo("100");
        assertThat(order.leavesQty()).isEqualByComparingTo("0");
        assertThat(order.avgPx()).isEqualByComparingTo("99.00");

        List<ExecutionReport> reports = executions.findByOrderId(orderId);
        assertThat(reports).extracting(ExecutionReport::execType)
                .contains(ExecType.PARTIAL_FILL, ExecType.FILL);
        assertThat(reports).allSatisfy(report -> assertThat(report.venue()).isEqualTo("VENUE-SLOW"));

        PositionRepository.PositionRow position = positions.find("ACC-1", "AAPL").orElseThrow();
        assertThat(position.netQty()).isEqualByComparingTo("100");
        assertThat(position.avgPx()).isEqualByComparingTo("99.00");

        assertThat(jdbc.queryForList("SELECT action FROM order_audit WHERE order_id = ? ORDER BY id",
                String.class, orderId)).contains("NEW", "SUBMIT", "PARTIAL_FILL", "FILL");
    }

    @Test
    void cancelPathMovesWorkingOrderToCanceledWithAuditActor() {
        String id = createViaRest("CO-CANCEL-1", "ACC-1", "100", "100.05");
        UUID orderId = UUID.fromString(id);
        awaitState(orderId, OrderState.WORKING);

        ResponseEntity<Map> cancel = rest.postForEntity("/api/orders/" + id + "/cancel",
                Map.of("actor", "ui:trader", "reason", "test"), Map.class);
        assertThat(cancel.getStatusCode().value()).isEqualTo(200);

        awaitState(orderId, OrderState.CANCELED);
        List<Map<String, Object>> audit = jdbc.queryForList(
                "SELECT action, actor FROM order_audit WHERE order_id = ? ORDER BY id", orderId);
        assertThat(audit).anySatisfy(row -> {
            assertThat(row.get("action")).isEqualTo("CANCEL_REQUEST");
            assertThat(row.get("actor")).isEqualTo("ui:trader");
        });
    }

    @Test
    void replacePathAmendsQuantityAndPrice() {
        String id = createViaRest("CO-REPLACE-1", "ACC-1", "100", "100.05");
        UUID orderId = UUID.fromString(id);
        awaitState(orderId, OrderState.WORKING);

        ResponseEntity<Map> amend = rest.postForEntity("/api/orders/" + id + "/amend",
                Map.of("qty", new BigDecimal("80"), "limitPrice", new BigDecimal("100.10"),
                        "actor", "ui:analyst"), Map.class);
        assertThat(amend.getStatusCode().value()).isEqualTo(200);

        await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                assertThat(orders.findById(orderId).orElseThrow().qty()).isEqualByComparingTo("80"));
        awaitState(orderId, OrderState.FILLED);
        Order order = orders.findById(orderId).orElseThrow();
        assertThat(order.qty()).isEqualByComparingTo("80");
        assertThat(order.cumQty()).isEqualByComparingTo("80");
        assertThat(jdbc.queryForList("SELECT action FROM order_audit WHERE order_id = ? ORDER BY id",
                String.class, orderId)).contains("REPLACE_REQUEST", "REPLACED");
    }

    @Test
    void cancelAfterFillIsRejectedByTheStateMachine() {
        String id = createViaRest("CO-CANCEL-RACE", "ACC-1", "100", "100.05");
        UUID orderId = UUID.fromString(id);
        awaitState(orderId, OrderState.FILLED);

        ResponseEntity<Map> cancel = rest.postForEntity("/api/orders/" + id + "/cancel",
                Map.of("actor", "ui:trader"), Map.class);

        assertThat(cancel.getStatusCode().value()).isEqualTo(409);
        assertThat(cancel.getBody().get("reason").toString()).contains("terminal");
        assertThat(orders.findById(orderId).orElseThrow().state()).isEqualTo(OrderState.FILLED);
    }

    @Test
    void multiVenueOrderReroutesRejectedSliceAndFullyFills() {
        String id = createViaRest("CO-MULTI-1", "ACC-1", "300", "100.05");
        UUID orderId = UUID.fromString(id);
        awaitState(orderId, OrderState.FILLED);

        Order order = orders.findById(orderId).orElseThrow();
        assertThat(order.cumQty()).isEqualByComparingTo("300");

        List<ExecutionReport> fills = executions.findByOrderId(orderId).stream()
                .filter(report -> report.execType() == ExecType.FILL
                        || report.execType() == ExecType.PARTIAL_FILL)
                .toList();
        BigDecimal filled = fills.stream().map(ExecutionReport::lastQty)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(filled).isEqualByComparingTo("300");
        assertThat(fills.stream().map(ExecutionReport::venue).distinct())
                .contains("VENUE-SLOW", "VENUE-B")
                .doesNotContain("VENUE-A");
    }

    @Test
    void preTradeRiskRejectsNotionalPositionFatFingerAndKillSwitch() {
        Order notional = orderService.handleNew(request("CO-RISK-NOTIONAL", "ACC-RISK", "100", "100.00"),
                null, "it");
        assertThat(notional.state()).isEqualTo(OrderState.REJECTED);
        assertThat(notional.rejectReason()).contains("MAX_ORDER_NOTIONAL");
        assertThat(jdbc.queryForList("SELECT action FROM order_audit WHERE order_id = ?",
                String.class, notional.id())).contains("RISK_REJECT");

        jdbc.update("INSERT INTO positions (account, symbol, net_qty, avg_px, realized_pnl)"
                + " VALUES ('ACC-POS', 'AAPL', 950, 100, 0)");
        Order position = orderService.handleNew(request("CO-RISK-POSITION", "ACC-POS", "100", "100.00"),
                null, "it");
        assertThat(position.state()).isEqualTo(OrderState.REJECTED);
        assertThat(position.rejectReason()).contains("POSITION_LIMIT");

        Order fatFinger = orderService.handleNew(request("CO-RISK-FAT", "ACC-FAT", "10", "110.00"),
                null, "it");
        assertThat(fatFinger.state()).isEqualTo(OrderState.REJECTED);
        assertThat(fatFinger.rejectReason()).contains("FAT_FINGER");

        killSwitch.setGlobal(true);
        try {
            Order blocked = orderService.handleNew(request("CO-RISK-KILL", "ACC-1", "10", "100.05"),
                    null, "it");
            assertThat(blocked.state()).isEqualTo(OrderState.REJECTED);
            assertThat(blocked.rejectReason()).contains("KILL_SWITCH_GLOBAL");
        } finally {
            killSwitch.setGlobal(false);
        }
    }

    @Test
    void prometheusExposesExpectedMetersAfterTraffic() throws Exception {
        orderService.handleNew(request("CO-METRICS-REJECT", "ACC-RISK", "100", "100.00"), null, "it");

        try (TestFixClient client = new TestFixClient(19876, "CLIENT2")) {
            client.sendLimitOrder("CO-METRICS-1", "ACC-1", "AAPL", quickfix.field.Side.BUY,
                    new BigDecimal("100"), new BigDecimal("100.05"));
            assertThat(client.awaitReport(5_000)).isNotNull();
        }
        UUID orderId = orders.findByClientOrderId("CO-METRICS-1").orElseThrow().id();
        awaitState(orderId, OrderState.FILLED);

        String metrics = rest.getForObject("/actuator/prometheus", String.class);
        assertThat(metrics).contains("orderdesk_ack_latency_seconds_count");
        assertThat(metrics).contains("orderdesk_risk_check_latency_seconds_count");
        assertThat(metrics).contains("orderdesk_orders_rejected_total");
        assertThat(metrics).contains("orderdesk_executions_total");
        assertThat(metrics).contains("orderdesk_orders_working");
        assertThat(metrics).contains("orderdesk_fix_session_up");
    }

    @Test
    void restartRecoveryReplaysDuplicatesExactlyOnce() throws Exception {
        OrderRequest original = request("CO-RESTART-1", "ACC-1", "100", "100.05");
        FixSessionContext context = new FixSessionContext("RESTART-TEST", 1);
        Order created = orderService.handleNew(original, context, "FIX:CLIENT1");
        awaitState(created.id(), OrderState.FILLED);
        long executionsBefore = executions.findByOrderId(created.id()).size();

        Order pending = orderService.handleNew(request("CO-RESTART-PENDING", "ACC-1", "10", "98.99"),
                null, "it");
        assertThat(pending.state()).isEqualTo(OrderState.PENDING_NEW);

        ConfigurableApplicationContext child = new SpringApplicationBuilder(OrderDeskApplication.class)
                .web(WebApplicationType.NONE)
                .run(
                        "--spring.datasource.url=" + environment.getProperty("spring.datasource.url"),
                        "--spring.datasource.username=" + environment.getProperty("spring.datasource.username"),
                        "--spring.datasource.password=" + environment.getProperty("spring.datasource.password"),
                        "--spring.flyway.enabled=true",
                        "--orderdesk.fix.enabled=false",
                        "--orderdesk.data-dir=" + SERVICE_DATA.resolve("restart"),
                        "--spring.main.banner-mode=off");
        try {
            RecoveryService recovery = child.getBean(RecoveryService.class);
            RecoveryService.RecoverySummary summary = recovery.recover();
            assertThat(summary.ordersLoaded()).isGreaterThanOrEqualTo(1);
            assertThat(summary.pending()).isGreaterThanOrEqualTo(1);
            assertThat(summary.positionsRestored()).isGreaterThanOrEqualTo(1);
            assertThat(summary.durationMs()).isGreaterThanOrEqualTo(0);

            OrderService restarted = child.getBean(OrderService.class);
            Order replayed = restarted.handleNew(original, context, "FIX:CLIENT1");
            assertThat(replayed.id()).isEqualTo(created.id());
            assertThat(jdbc.queryForObject("SELECT count(*) FROM orders WHERE client_order_id = ?",
                    Long.class, "CO-RESTART-1")).isEqualTo(1);
            assertThat(executions.findByOrderId(created.id())).hasSize((int) executionsBefore);

            ExecutionReport existing = executions.findByOrderId(created.id()).get(0);
            restarted.applyExecutionReport(existing, "FIX:VENUE-SLOW");
            assertThat(executions.findByOrderId(created.id())).hasSize((int) executionsBefore);
        } finally {
            child.close();
        }
    }
}
