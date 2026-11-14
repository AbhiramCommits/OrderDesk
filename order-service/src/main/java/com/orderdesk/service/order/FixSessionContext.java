package com.orderdesk.service.order;

/** Inbound FIX session coordinates used for durable idempotency. */
public record FixSessionContext(String sessionId, long msgSeqNum) {

    public static FixSessionContext none() {
        return null;
    }
}
