package com.orderdesk.service.order;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.orderdesk.core.domain.Order;
import com.orderdesk.core.domain.OrderRequest;
import com.orderdesk.core.domain.OrderState;
import com.orderdesk.core.domain.OrderType;
import com.orderdesk.core.domain.Side;
import com.orderdesk.core.domain.TimeInForce;
import com.orderdesk.service.persistence.AuditRepository;
import com.orderdesk.service.persistence.OrderRepository;
import com.orderdesk.service.persistence.PositionRepository;
import com.orderdesk.service.recovery.RecoveryService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class OrderIdempotencyIntegrationTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16")
            .withDatabaseName("orderdesk").withUsername("orderdesk").withPassword("orderdesk");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("orderdesk.fix.enabled", () -> "false");
        registry.add("orderdesk.risk.reference-prices", () -> "AAPL:187.25");
    }

    @Autowired
    OrderService orderService;

    @Autowired
    OrderRepository orders;

    @Autowired
    AuditRepository audit;

    @Autowired
    PositionRepository positions;

    @Autowired
    RecoveryService recoveryService;

    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void clean() {
        jdbc.execute("TRUNCATE order_audit, executions, processed_fix_messages, orders, positions");
    }

    private static OrderRequest request(String clientOrderId) {
        return new OrderRequest(clientOrderId, "ACC-1", "AAPL", Side.BUY, OrderType.LIMIT, TimeInForce.DAY,
                new BigDecimal("100"), new BigDecimal("187.25"));
    }

    @Test
    void replayingTheSameFixMessageYieldsOneOrderAndOneAuditChain() {
        FixSessionContext fix = new FixSessionContext("CLIENT1->ORDERDESK", 42);

        Order first = orderService.handleNew(request("CO-REPLAY-1"), fix, "FIX:CLIENT1");
        Order second = orderService.handleNew(request("CO-REPLAY-1"), fix, "FIX:CLIENT1");

        assertThat(second.id()).isEqualTo(first.id());
        assertThat(orders.findByClientOrderId("CO-REPLAY-1")).isPresent();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM orders", Long.class)).isEqualTo(1);
        assertThat(audit.findByOrderId(first.id())).extracting(AuditRepository.AuditEntry::action)
                .containsExactly("NEW", "SUBMIT");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM processed_fix_messages", Long.class)).isEqualTo(1);
        assertThat(first.state()).isEqualTo(OrderState.PENDING_NEW);
    }

    @Test
    void duplicateClientOrderIdFromAnotherSessionIsANoOp() {
        Order first = orderService.handleNew(request("CO-DUP-1"),
                new FixSessionContext("CLIENT1->ORDERDESK", 7), "FIX:CLIENT1");
        Order second = orderService.handleNew(request("CO-DUP-1"),
                new FixSessionContext("CLIENT2->ORDERDESK", 1), "FIX:CLIENT2");

        assertThat(second.id()).isEqualTo(first.id());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM orders", Long.class)).isEqualTo(1);
        assertThat(audit.findByOrderId(first.id())).hasSize(2);
    }

    @Test
    void ackAndFillsPersistAuditAndPositionInOneChain() {
        Order order = orderService.handleNew(request("CO-FLOW-1"), null, "ui:trader");

        orderService.applyExecutionReport(com.orderdesk.core.domain.ExecutionReport.ack(order.id(), "VENUE-A",
                "EXEC-ACK-1"), "FIX:VENUE-A");
        order = orderService.applyExecutionReport(com.orderdesk.core.domain.ExecutionReport.fill(order.id(),
                "VENUE-A", "EXEC-FILL-1", new BigDecimal("40"), new BigDecimal("187.25"), false), "FIX:VENUE-A");
        order = orderService.applyExecutionReport(com.orderdesk.core.domain.ExecutionReport.fill(order.id(),
                "VENUE-A", "EXEC-FILL-2", new BigDecimal("60"), new BigDecimal("187.30"), true), "FIX:VENUE-A");

        assertThat(order.state()).isEqualTo(OrderState.FILLED);
        assertThat(order.cumQty()).isEqualByComparingTo("100");
        assertThat(order.avgPx()).isEqualByComparingTo("187.28");
        assertThat(audit.findByOrderId(order.id())).extracting(AuditRepository.AuditEntry::action)
                .containsExactly("NEW", "SUBMIT", "NEW", "PARTIAL_FILL", "FILL");
        PositionRepository.PositionRow position = positions.find("ACC-1", "AAPL").orElseThrow();
        assertThat(position.netQty()).isEqualByComparingTo("100");
        assertThat(position.avgPx()).isEqualByComparingTo("187.28");
    }

    @Test
    void duplicateExecutionIdDoesNotChangeStateOrPosition() {
        Order order = orderService.handleNew(request("CO-EXEC-DUP"), null, "ui:trader");
        orderService.applyExecutionReport(com.orderdesk.core.domain.ExecutionReport.ack(order.id(), "VENUE-A",
                "EXEC-A-1"), "FIX:VENUE-A");
        orderService.applyExecutionReport(com.orderdesk.core.domain.ExecutionReport.fill(order.id(), "VENUE-A",
                "EXEC-DUP-1", new BigDecimal("10"), new BigDecimal("187.25"), false), "FIX:VENUE-A");

        Order afterReplay = orderService.applyExecutionReport(com.orderdesk.core.domain.ExecutionReport.fill(
                order.id(), "VENUE-A", "EXEC-DUP-1", new BigDecimal("10"), new BigDecimal("187.25"), false),
                "FIX:VENUE-A");

        assertThat(afterReplay.cumQty()).isEqualByComparingTo("10");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM executions", Long.class)).isEqualTo(2);
        PositionRepository.PositionRow position = positions.find("ACC-1", "AAPL").orElseThrow();
        assertThat(position.netQty()).isEqualByComparingTo("10");
    }

    @Test
    void recoveryRebuildsIndexAndCountsLiveOrders() {
        orderService.handleNew(request("CO-REC-1"), null, "ui:trader");
        Order filled = orderService.handleNew(new OrderRequest("CO-REC-2", "ACC-1", "AAPL", Side.BUY,
                OrderType.LIMIT, TimeInForce.DAY, new BigDecimal("200"), new BigDecimal("187.25")),
                null, "ui:trader");
        orderService.applyExecutionReport(com.orderdesk.core.domain.ExecutionReport.ack(filled.id(), "VENUE-A",
                "EXEC-R-ACK"), "FIX:VENUE-A");

        RecoveryService.RecoverySummary summary = recoveryService.recover();

        assertThat(summary.ordersLoaded()).isEqualTo(2);
        assertThat(summary.working()).isEqualTo(1);
        assertThat(summary.pending()).isEqualTo(1);
    }

    @Test
    void auditTrailRecordsEveryTransitionWithActor() {
        Order order = orderService.handleNew(request("CO-AUDIT-1"), null, "ui:alice");
        orderService.applyExecutionReport(com.orderdesk.core.domain.ExecutionReport.ack(order.id(), "VENUE-A",
                "EXEC-AUD-ACK"), "FIX:VENUE-A");
        orderService.handleCancel(order.id(), "ui:alice");

        List<AuditRepository.AuditEntry> chain = audit.findByOrderId(order.id());
        assertThat(chain).extracting(AuditRepository.AuditEntry::actor)
                .containsExactly("ui:alice", "ui:alice", "FIX:VENUE-A", "ui:alice");
        assertThat(chain).extracting(AuditRepository.AuditEntry::toState)
                .containsExactly("NEW", "PENDING_NEW", "WORKING", "PENDING_CANCEL");
        assertThat(chain.get(3).detail()).containsKeys("reason");
    }

    @Test
    void identifiersAreUuidsAndNoOrderRowsAreLost() {
        Order order = orderService.handleNew(request("CO-UUID-1"), null, "ui:trader");
        UUID id = order.id();

        assertThat(orders.findById(id)).isPresent();
        assertThat(orders.find("ACC-1", null, OrderState.PENDING_NEW, null, 10)).hasSize(1);
        assertThat(orders.find(null, "AAPL", OrderState.PENDING_NEW, null, 10)).hasSize(1);
        assertThat(orders.find(null, null, OrderState.WORKING, null, 10)).isEmpty();
    }

    @Test
    void helpersAreResilientToEmptyTables() {
        assertThat(orders.listNonTerminal()).isEmpty();
        assertThat(audit.count()).isZero();
        assertThat(positions.count()).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM risk_limits", Long.class)).isEqualTo(2);
    }
}
