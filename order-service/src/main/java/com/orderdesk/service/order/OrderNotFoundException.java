package com.orderdesk.service.order;

import java.util.UUID;

public class OrderNotFoundException extends RuntimeException {

    public OrderNotFoundException(UUID id) {
        super("order not found: " + id);
    }

    public OrderNotFoundException(String clientOrderId) {
        super("order not found: " + clientOrderId);
    }
}
