package com.orderdesk.service.api;

import java.io.IOException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.orderdesk.service.api.dto.ApiDtos.OrderView;
import com.orderdesk.service.order.OrderChangedEvent;
import com.orderdesk.service.risk.KillSwitchService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Server-Sent Events hub. Pushes order updates, executions, risk rejects and
 * kill-switch changes to every connected blotter, with periodic heartbeats.
 */
@Component
public class SseBroadcaster {

    private static final Logger log = LoggerFactory.getLogger(SseBroadcaster.class);

    private final List<SseEmitter> emitters = new CopyOnWriteArrayList<>();
    private final ObjectMapper objectMapper;

    public SseBroadcaster(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public SseEmitter subscribe() {
        SseEmitter emitter = new SseEmitter(0L);
        emitter.onCompletion(() -> emitters.remove(emitter));
        emitter.onTimeout(() -> emitters.remove(emitter));
        emitter.onError(error -> emitters.remove(emitter));
        emitters.add(emitter);
        try {
            Map<String, Object> hello = new LinkedHashMap<>();
            hello.put("type", "HELLO");
            hello.put("at", Instant.now().toString());
            emitter.send(SseEmitter.event().name("hello").data(objectMapper.writeValueAsString(hello)));
        } catch (IOException e) {
            emitters.remove(emitter);
        }
        return emitter;
    }

    @EventListener
    public void onOrderChanged(OrderChangedEvent event) {
        if (event.order() == null) {
            return;
        }
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", event.type());
        payload.put("execType", event.execType() == null ? null : event.execType().name());
        payload.put("order", OrderView.from(event.order()));
        payload.put("at", event.at().toString());
        String name = "RISK_REJECT".equals(event.type()) ? "risk" : "order";
        broadcast(name, payload);
    }

    @EventListener
    public void onKillSwitch(KillSwitchChangedEvent event) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", "KILL_SWITCH");
        payload.put("global", event.state().global());
        payload.put("accounts", event.state().accounts());
        payload.put("actor", event.actor());
        payload.put("at", event.at().toString());
        broadcast("kill-switch", payload);
    }

    @Scheduled(fixedRate = 15_000)
    public void heartbeat() {
        broadcast("ping", Map.of("at", Instant.now().toString()));
    }

    private void broadcast(String name, Map<String, Object> payload) {
        if (emitters.isEmpty()) {
            return;
        }
        String json;
        try {
            json = objectMapper.writeValueAsString(payload);
        } catch (Exception e) {
            log.warn("cannot serialize SSE payload", e);
            return;
        }
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event().name(name).data(json));
            } catch (Exception e) {
                emitters.remove(emitter);
            }
        }
    }
}
