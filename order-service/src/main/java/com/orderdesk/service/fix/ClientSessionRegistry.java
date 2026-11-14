package com.orderdesk.service.fix;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.stereotype.Component;
import quickfix.SessionID;

/** Maps an order back to the client FIX session that submitted it. */
@Component
public class ClientSessionRegistry {

    private final Map<UUID, SessionID> sessionByOrder = new ConcurrentHashMap<>();

    public void bind(UUID orderId, SessionID sessionId) {
        sessionByOrder.put(orderId, sessionId);
    }

    public Optional<SessionID> find(UUID orderId) {
        return Optional.ofNullable(sessionByOrder.get(orderId));
    }

    public void unbind(UUID orderId) {
        sessionByOrder.remove(orderId);
    }
}
