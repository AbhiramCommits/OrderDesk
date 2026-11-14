package com.orderdesk.core.risk;

import java.util.Optional;

/** Check 5: account-level and global kill switches. */
public final class KillSwitchCheck implements RiskCheck {

    @Override
    public Optional<RiskReject> check(RiskContext context) {
        if (context.globalKillSwitch()) {
            return Optional.of(RiskReject.of(RiskRejectReason.KILL_SWITCH_GLOBAL,
                    "all new orders are blocked by the global kill switch"));
        }
        if (context.accountKillSwitch()) {
            return Optional.of(RiskReject.of(RiskRejectReason.KILL_SWITCH_ACCOUNT,
                    "account " + context.request().account() + " is blocked by its kill switch"));
        }
        return Optional.empty();
    }

    @Override
    public String name() {
        return "kill-switch";
    }
}
