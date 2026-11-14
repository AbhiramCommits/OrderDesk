package com.orderdesk.core.domain;

public enum ExecType {
    NEW,
    PARTIAL_FILL,
    FILL,
    CANCELED,
    REJECTED,
    REPLACED,
    CANCEL_REJECTED,
    REPLACE_REJECTED,
    EXPIRED
}
