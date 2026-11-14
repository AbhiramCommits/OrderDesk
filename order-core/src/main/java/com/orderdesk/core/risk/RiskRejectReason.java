package com.orderdesk.core.risk;

/**
 * Typed pre-trade reject reasons. {@link #fixText()} is what lands in FIX tag 58
 * and in the blotter's reject column.
 */
public enum RiskRejectReason {
    MAX_ORDER_QTY("order quantity exceeds limit"),
    MAX_ORDER_NOTIONAL("order notional exceeds limit"),
    POSITION_LIMIT("projected position exceeds limit"),
    FAT_FINGER("limit price outside fat-finger band"),
    DUPLICATE_ORDER("duplicate order within window"),
    SELF_CROSS("self-cross with a working order"),
    KILL_SWITCH_ACCOUNT("account kill switch active"),
    KILL_SWITCH_GLOBAL("global kill switch active"),
    TRADING_DISABLED("trading disabled for account/symbol");

    private final String description;

    RiskRejectReason(String description) {
        this.description = description;
    }

    public String description() {
        return description;
    }

    public String fixText() {
        return "RISK_REJECT " + name() + ": " + description;
    }
}
