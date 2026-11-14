package com.orderdesk.service.api;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.orderdesk.service.api.dto.ApiDtos.KillSwitchBody;
import com.orderdesk.service.api.dto.ApiDtos.RiskLimitView;
import com.orderdesk.service.risk.KillSwitchService;
import com.orderdesk.service.persistence.RiskLimitRepository;
import com.orderdesk.service.risk.RiskLimitService;
import com.orderdesk.service.risk.RiskRejectRegistry;
import com.orderdesk.service.risk.RiskService;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/risk")
public class RiskController {

    private final RiskLimitService limits;
    private final RiskLimitRepository limitRepository;
    private final KillSwitchService killSwitch;
    private final RiskRejectRegistry rejects;
    private final RiskService riskService;
    private final ApplicationEventPublisher events;

    public RiskController(RiskLimitService limits, RiskLimitRepository limitRepository,
                          KillSwitchService killSwitch, RiskRejectRegistry rejects, RiskService riskService,
                          ApplicationEventPublisher events) {
        this.limits = limits;
        this.limitRepository = limitRepository;
        this.killSwitch = killSwitch;
        this.rejects = rejects;
        this.riskService = riskService;
        this.events = events;
    }

    @GetMapping("/limits")
    public List<RiskLimitView> limits() {
        return limitRepository.findAll().stream()
                .map(l -> new RiskLimitView(l.id(), l.account(), l.symbol(), l.maxOrderNotional(),
                        l.maxPositionQty(), l.maxOrderQty(), l.fatFingerBps(), l.enabled()))
                .toList();
    }

    @GetMapping("/kill-switch")
    public KillSwitchService.KillSwitchState killSwitch() {
        return killSwitch.state();
    }

    @PostMapping("/kill-switch")
    public KillSwitchService.KillSwitchState setKillSwitch(@RequestBody KillSwitchBody body) {
        if (body == null || body.enabled() == null) {
            throw new IllegalArgumentException("enabled is required");
        }
        String scope = body.scope() == null ? "GLOBAL" : body.scope().toUpperCase(Locale.ROOT);
        KillSwitchService.KillSwitchState state;
        if ("GLOBAL".equals(scope)) {
            state = killSwitch.setGlobal(body.enabled());
        } else if ("ACCOUNT".equals(scope)) {
            if (body.account() == null || body.account().isBlank()) {
                throw new IllegalArgumentException("account is required for ACCOUNT scope");
            }
            state = killSwitch.setAccount(body.account(), body.enabled());
        } else {
            throw new IllegalArgumentException("scope must be GLOBAL or ACCOUNT");
        }
        events.publishEvent(new KillSwitchChangedEvent(state,
                body.actor() == null ? "ui:risk" : body.actor(), java.time.Instant.now()));
        return state;
    }

    @GetMapping("/rejects")
    public Map<String, Object> rejects() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("total", rejects.total());
        result.put("byReason", rejects.snapshot());
        return result;
    }

    @GetMapping("/checks")
    public List<String> checks() {
        return riskService.checks();
    }
}
