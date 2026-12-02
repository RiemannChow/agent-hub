package com.riemann.agent.infrastructure.feedback;

import java.time.Instant;
import java.util.Map;

/** Regression case derived from a user feedback signal. */
public record EvalCase(
        String id,
        String sourceFeedbackId,
        String userId,
        String question,
        String category,
        Map<String, String> assertions,
        boolean enabled,
        String configVersion,
        Instant createdAt) {

    public EvalCase {
        assertions = assertions == null ? Map.of() : Map.copyOf(assertions);
        category = category == null ? "feedback" : category;
        configVersion = configVersion == null ? "" : configVersion;
        createdAt = createdAt == null ? Instant.now() : createdAt;
    }
}
