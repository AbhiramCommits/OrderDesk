package com.orderdesk.core.risk;

import java.math.BigDecimal;

/**
 * Risk limits for an account, optionally narrowed to one symbol. A null symbol
 * means the row applies at account level.
 */
public record RiskLimit(
        String account,
        String symbol,
        BigDecimal maxOrderNotional,
        BigDecimal maxPositionQty,
        BigDecimal maxOrderQty,
        BigDecimal fatFingerBps,
        boolean enabled) {

    public static RiskLimit defaults(String account, String symbol) {
        return new RiskLimit(account, symbol, new BigDecimal("1000000"), new BigDecimal("100000"),
                new BigDecimal("100000"), new BigDecimal("500"), true);
    }
}
