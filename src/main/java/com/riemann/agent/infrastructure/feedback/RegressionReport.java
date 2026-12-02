package com.riemann.agent.infrastructure.feedback;

import java.time.Instant;
import java.util.List;

/** Aggregate regression outcome for one configuration version. */
public record RegressionReport(
        String configVersion,
        int passedCount,
        int failedCount,
        List<RegressionResult> results,
        Instant evaluatedAt) {

    public RegressionReport {
        results = results == null ? List.of() : List.copyOf(results);
        configVersion = configVersion == null ? "" : configVersion;
        evaluatedAt = evaluatedAt == null ? Instant.now() : evaluatedAt;
    }

    public boolean healthy(int failureThreshold) {
        return failedCount < failureThreshold;
    }
}
