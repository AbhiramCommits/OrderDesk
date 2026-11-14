package com.orderdesk.service.risk;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

import com.orderdesk.service.config.OrderDeskProperties;
import org.springframework.stereotype.Component;

/** Simulated mark/reference prices per symbol, configured via ORDERDESK_REFERENCE_PRICES. */
@Component
public class ReferencePriceService {

    private final Map<String, BigDecimal> prices = new HashMap<>();
    private final BigDecimal defaultPrice;

    public ReferencePriceService(OrderDeskProperties properties) {
        this.defaultPrice = properties.getRisk().getDefaultReferencePrice();
        String configured = properties.getRisk().getReferencePrices();
        if (configured != null && !configured.isBlank()) {
            for (String pair : configured.split(",")) {
                String[] parts = pair.split(":");
                if (parts.length == 2) {
                    prices.put(parts[0].trim().toUpperCase(), new BigDecimal(parts[1].trim()));
                }
            }
        }
    }

    public BigDecimal price(String symbol) {
        return prices.getOrDefault(symbol == null ? "" : symbol.toUpperCase(), defaultPrice);
    }

    public Map<String, BigDecimal> all() {
        return Map.copyOf(prices);
    }
}
