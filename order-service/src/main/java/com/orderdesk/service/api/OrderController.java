package com.orderdesk.service.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.orderdesk.core.domain.Order;
import com.orderdesk.core.domain.OrderRequest;
import com.orderdesk.core.domain.OrderState;
import com.orderdesk.core.domain.OrderType;
import com.orderdesk.core.domain.Side;
import com.orderdesk.core.domain.TimeInForce;
import com.orderdesk.service.api.dto.ApiDtos.AmendBody;
import com.orderdesk.service.api.dto.ApiDtos.AuditView;
import com.orderdesk.service.api.dto.ApiDtos.CancelBody;
import com.orderdesk.service.api.dto.ApiDtos.ExecutionView;
import com.orderdesk.service.api.dto.ApiDtos.NewOrderBody;
import com.orderdesk.service.api.dto.ApiDtos.OrderDetailView;
import com.orderdesk.service.api.dto.ApiDtos.OrderView;
import com.orderdesk.service.order.OrderService;
import com.orderdesk.service.persistence.AuditRepository;
import com.orderdesk.service.persistence.ExecutionRepository;
import com.orderdesk.service.persistence.OrderRepository;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private final OrderService orderService;
    private final OrderRepository orders;
    private final ExecutionRepository executions;
    private final AuditRepository audit;

    public OrderController(OrderService orderService, OrderRepository orders, ExecutionRepository executions,
                           AuditRepository audit) {
        this.orderService = orderService;
        this.orders = orders;
        this.executions = executions;
        this.audit = audit;
    }

    @GetMapping
    public List<OrderView> list(@RequestParam(required = false) String account,
                                @RequestParam(required = false) String symbol,
                                @RequestParam(required = false) String state,
                                @RequestParam(required = false) Instant since,
                                @RequestParam(defaultValue = "500") int limit) {
        OrderState orderState = state == null || state.isBlank() ? null : OrderState.valueOf(state.toUpperCase());
        return orders.find(account, symbol, orderState, since, limit).stream().map(OrderView::from).toList();
    }

    @GetMapping("/{id}")
    public OrderDetailView get(@PathVariable UUID id) {
        Order order = orderService.get(id);
        return new OrderDetailView(OrderView.from(order),
                executions.findByOrderId(id).stream().map(ExecutionView::from).toList(),
                audit.findByOrderId(id).stream().map(AuditView::from).toList());
    }

    @PostMapping
    public OrderView create(@RequestBody NewOrderBody body) {
        OrderRequest request = toRequest(body);
        Order order = orderService.handleNew(request, actor(body.actor()));
        return OrderView.from(order);
    }

    @PostMapping("/{id}/cancel")
    public OrderView cancel(@PathVariable UUID id, @RequestBody(required = false) CancelBody body) {
        return OrderView.from(orderService.handleCancel(id, actor(body == null ? null : body.actor())));
    }

    @PostMapping("/{id}/amend")
    public OrderView amend(@PathVariable UUID id, @RequestBody AmendBody body) {
        if (body == null) {
            throw new IllegalArgumentException("amend body is required");
        }
        return OrderView.from(orderService.handleReplace(id, body.qty(), body.limitPrice(), actor(body.actor())));
    }

    private static String actor(String actor) {
        return actor == null || actor.isBlank() ? "ui:trader" : actor;
    }

    private static OrderRequest toRequest(NewOrderBody body) {
        if (body == null) {
            throw new IllegalArgumentException("order body is required");
        }
        String clientOrderId = body.clientOrderId() == null || body.clientOrderId().isBlank()
                ? "UI-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase()
                : body.clientOrderId();
        return new OrderRequest(clientOrderId, body.account(), body.symbol(),
                Side.valueOf(upper(body.side(), "BUY")),
                OrderType.valueOf(upper(body.orderType(), "LIMIT")),
                TimeInForce.valueOf(upper(body.timeInForce(), "DAY")),
                body.qty(), body.limitPrice());
    }

    private static String upper(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.toUpperCase();
    }
}
