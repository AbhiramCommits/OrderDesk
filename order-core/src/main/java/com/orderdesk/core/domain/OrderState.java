package com.orderdesk.core.domain;

public enum OrderState {
    NEW,
    PENDING_NEW,
    WORKING,
    PENDING_CANCEL,
    PENDING_REPLACE,
    PARTIALLY_FILLED,
    FILLED,
    CANCELED,
    REJECTED,
    EXPIRED;

    public boolean isTerminal() {
        return this == FILLED || this == CANCELED || this == REJECTED || this == EXPIRED;
    }

    public boolean isPending() {
        return this == PENDING_NEW || this == PENDING_CANCEL || this == PENDING_REPLACE;
    }

    public boolean isLive() {
        return !isTerminal();
    }
}
