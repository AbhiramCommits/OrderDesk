package com.orderdesk.service.api;

import java.util.Map;

import com.orderdesk.service.order.OrderNotFoundException;
import com.orderdesk.service.order.OrderRejectedException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(OrderNotFoundException.class)
    public ResponseEntity<Map<String, Object>> notFound(OrderNotFoundException e) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(Map.of("error", "ORDERS_NOT_FOUND", "reason", e.getMessage()));
    }

    @ExceptionHandler(OrderRejectedException.class)
    public ResponseEntity<Map<String, Object>> rejected(OrderRejectedException e) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Map.of("error", "ORDER_REJECTED", "reason", e.reason()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> badRequest(IllegalArgumentException e) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(Map.of("error", "BAD_REQUEST", "reason", e.getMessage() == null ? "invalid request" : e.getMessage()));
    }
}
