package com.riemann.agent.infrastructure.toolkit.policy;

import com.riemann.agent.infrastructure.toolkit.tools.AgentCallContext;
import com.riemann.limen.sdk.Decision;
import java.util.Map;
import reactor.core.publisher.Mono;

/** External decision source used by the tool gate. Kept as an interface for testing. */
public interface LimenDecisionSource {

    Mono<Outcome> decide(String tool, Map<String, Object> arguments, AgentCallContext context);

    /** {@code checked=false} means the source is disabled and local policy stays authoritative. */
    record Outcome(boolean checked, Decision decision) {

        public static Outcome skipped() {
            return new Outcome(false, null);
        }

        public static Outcome checked(Decision decision) {
            return new Outcome(true, decision);
        }
    }
}
