package com.orderdesk.core.risk;

import java.util.List;
import java.util.Optional;

/** Ordered, side-effect-free pre-trade risk engine. */
public final class RiskEngine {

    private final List<RiskCheck> checks;

    public RiskEngine(List<RiskCheck> checks) {
        this.checks = List.copyOf(checks);
    }

    public RiskDecision evaluate(RiskContext context) {
        for (RiskCheck check : checks) {
            Optional<RiskReject> reject = check.check(context);
            if (reject.isPresent()) {
                return RiskDecision.deny(reject.get(), check.name());
            }
        }
        return RiskDecision.allow();
    }

    public List<String> checkNames() {
        return checks.stream().map(RiskCheck::name).toList();
    }

    public record RiskDecision(boolean accepted, RiskReject reject, String failedCheck) {

        public static RiskDecision allow() {
            return new RiskDecision(true, null, null);
        }

        public static RiskDecision deny(RiskReject reject, String check) {
            return new RiskDecision(false, reject, check);
        }

        public String rejectText() {
            if (accepted || reject == null) {
                return null;
            }
            return reject.fixText();
        }
    }
}
