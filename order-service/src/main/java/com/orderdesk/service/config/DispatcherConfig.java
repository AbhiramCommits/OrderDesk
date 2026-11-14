package com.orderdesk.service.config;

import com.orderdesk.service.order.OrderDispatcher;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class DispatcherConfig {

    /**
     * Fallback dispatcher used before/without a venue transport. Orders still
     * move through the persisted state machine; nothing is sent anywhere.
     */
    @Bean
    @ConditionalOnProperty(name = "orderdesk.fix.enabled", havingValue = "false")
    public OrderDispatcher noopOrderDispatcher() {
        return new OrderDispatcher() {
            @Override
            public void dispatch(com.orderdesk.core.domain.Order order, java.math.BigDecimal limitPrice) {
                // no venue transport configured
            }

            @Override
            public void cancel(com.orderdesk.core.domain.Order order) {
                // no venue transport configured
            }

            @Override
            public void replace(com.orderdesk.core.domain.Order order, java.math.BigDecimal newQty,
                                java.math.BigDecimal newLimitPrice) {
                // no venue transport configured
            }

            @Override
            public java.util.List<VenueStatus> venueStatus() {
                return java.util.List.of();
            }
        };
    }
}
