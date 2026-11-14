package com.orderdesk.service.routing;

import com.orderdesk.core.routing.BestPriceRouter;
import com.orderdesk.core.routing.LatencyWeightedSplitRouter;
import com.orderdesk.core.routing.SmartOrderRouter;
import com.orderdesk.service.config.OrderDeskProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RouterConfig {

    @Bean
    public SmartOrderRouter smartOrderRouter(OrderDeskProperties properties) {
        String strategy = properties.getRouter().getStrategy();
        if ("LATENCY_WEIGHTED".equalsIgnoreCase(strategy)) {
            return new LatencyWeightedSplitRouter();
        }
        return new BestPriceRouter();
    }
}
