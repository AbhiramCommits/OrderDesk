package com.orderdesk.core.routing;

import java.math.BigDecimal;

/** One child order slice sent to a venue. */
public record ChildOrderSlice(String venueId, BigDecimal qty, BigDecimal price) {
}
