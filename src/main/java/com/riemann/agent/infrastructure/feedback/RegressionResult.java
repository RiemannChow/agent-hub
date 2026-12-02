package com.riemann.agent.infrastructure.feedback;

import java.time.Instant;
import java.util.List;

/** Result of replaying one generated evaluation case. */
public record RegressionResult(
        String caseId,
        boolean passed,
        List<String> failedAssertions,
        String observedAnswer,
        Instant evaluatedAt) {

    public RegressionResult {
        failedAssertions = failedAssertions == null ? List.of() : List.copyOf(failedAssertions);
        observedAnswer = observedAnswer == null ? "" : observedAnswer;
        evaluatedAt = evaluatedAt == null ? Instant.now() : evaluatedAt;
    }
}
