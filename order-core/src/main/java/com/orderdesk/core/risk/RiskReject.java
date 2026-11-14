package com.orderdesk.core.risk;

/** A single pre-trade rejection with a typed reason and human detail. */
public record RiskReject(RiskRejectReason reason, String detail) {

    public static RiskReject of(RiskRejectReason reason, String detail) {
        return new RiskReject(reason, detail);
    }

    /** Text sent to clients in FIX tag 58 (Text) and persisted on the order. */
    public String fixText() {
        return reason.fixText() + (detail == null || detail.isBlank() ? "" : " - " + detail);
    }
}
