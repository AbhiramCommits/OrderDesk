package com.orderdesk.core.domain;

public record TransitionResult(boolean applied, Order order, String reason) {

    public static TransitionResult accepted(Order order) {
        return new TransitionResult(true, order, null);
    }

    public static TransitionResult rejected(Order order, String reason) {
        return new TransitionResult(false, order, reason);
    }
}
