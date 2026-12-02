package com.riemann.agent.infrastructure.feedback;

import com.riemann.agent.infrastructure.configuration.ConfigSnapshot;
import com.riemann.agent.infrastructure.configuration.ConfigSnapshotProvider;
import com.riemann.agent.infrastructure.configuration.FeatureContext;
import com.riemann.agent.infrastructure.configuration.FeatureDecision;
import com.riemann.agent.infrastructure.configuration.FeatureGate;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Connects production feedback regressions to the existing feature gate and config snapshot. */
public class FeedbackGateService {

    public record GateDecision(
            String key,
            boolean enabled,
            String rule,
            String configVersion,
            RegressionReport report) {}

    public record RollbackAudit(
            String key, String userId, String configVersion, String reason, Instant at) {}

    private final RegressionRunner runner;
    private final ConfigSnapshotProvider snapshots;
    private final FeatureGate featureGate;
    private final List<RollbackAudit> audits = new CopyOnWriteArrayList<>();

    public FeedbackGateService(
            RegressionRunner runner,
            ConfigSnapshotProvider snapshots,
            FeatureGate featureGate) {
        this.runner = runner;
        this.snapshots = snapshots;
        this.featureGate = featureGate;
    }

    /** Returns the effective decision, forcing a rollback when regressions cross the threshold. */
    public GateDecision evaluate(String key, String userId, int failureThreshold) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("key must not be blank");
        }
        if (failureThreshold < 1) {
            throw new IllegalArgumentException("failureThreshold must be at least 1");
        }
        ConfigSnapshot snapshot = snapshots.current();
        RegressionReport report = runner.run(userId, snapshot.version());
        FeatureDecision baseline =
                featureGate.evaluate(key, FeatureContext.of(userId, null, null), "true");
        if (!report.healthy(failureThreshold)) {
            audits.add(
                    new RollbackAudit(
                            key,
                            userId,
                            snapshot.version(),
                            "feedback regression " + report.failedCount() + "/" + report.results().size(),
                            Instant.now()));
            return new GateDecision(
                    key, false, "feedback-auto-rollback", snapshot.version(), report);
        }
        return new GateDecision(
                key, baseline.isEnabled(), baseline.matchedRule(), snapshot.version(), report);
    }

    public List<RollbackAudit> rollbacks(String userId) {
        return audits.stream().filter(audit -> audit.userId().equals(userId)).toList();
    }
}
