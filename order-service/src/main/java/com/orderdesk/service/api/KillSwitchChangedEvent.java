package com.orderdesk.service.api;

import java.time.Instant;
import java.util.Map;

import com.orderdesk.service.risk.KillSwitchService;

/** Published when the global or an account kill switch changes. */
public record KillSwitchChangedEvent(KillSwitchService.KillSwitchState state, String actor, Instant at) {
}
