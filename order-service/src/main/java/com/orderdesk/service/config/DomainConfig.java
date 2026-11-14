package com.orderdesk.service.config;

import com.orderdesk.core.statemachine.OrderStateMachine;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class DomainConfig {

    @Bean
    public OrderStateMachine orderStateMachine() {
        return new OrderStateMachine();
    }
}
