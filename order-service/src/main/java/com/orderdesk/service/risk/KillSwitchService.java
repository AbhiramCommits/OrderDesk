package com.orderdesk.service.risk;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import com.orderdesk.service.config.OrderDeskProperties;
import org.springframework.stereotype.Service;

/** In-memory account and global kill switches. */
@Service
public class KillSwitchService {

    private final AtomicBoolean global;
    private final Set<String> blockedAccounts = ConcurrentHashMap.newKeySet();

    public KillSwitchService(OrderDeskProperties properties) {
        this.global = new AtomicBoolean(properties.getRisk().isKillSwitch());
    }

    public boolean isGlobalEnabled() {
        return global.get();
    }

    public boolean isAccountBlocked(String account) {
        return account != null && blockedAccounts.contains(account);
    }

    public synchronized KillSwitchState setGlobal(boolean enabled) {
        global.set(enabled);
        return state();
    }

    public synchronized KillSwitchState setAccount(String account, boolean enabled) {
        if (enabled) {
            blockedAccounts.add(account);
        } else {
            blockedAccounts.remove(account);
        }
        return state();
    }

    public KillSwitchState state() {
        return new KillSwitchState(global.get(), Set.copyOf(blockedAccounts));
    }

    public record KillSwitchState(boolean global, Set<String> accounts) {
        public Map<String, Object> asMap() {
            return Map.of("global", global, "accounts", accounts);
        }
    }
}
