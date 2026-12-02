package com.riemann.agent.infrastructure.feedback;

import com.riemann.agent.infrastructure.configuration.ConfigSnapshotProvider;
import com.riemann.agent.infrastructure.configuration.FeatureGate;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires feedback-to-eval generation, regression replay and gate rollback. */
@Configuration
public class FeedbackConfig {

    @Bean
    public EvalCaseStore feedbackEvalCaseStore() {
        return new InMemoryEvalCaseStore(200);
    }

    @Bean
    public EvalCaseGenerator evalCaseGenerator() {
        return new EvalCaseGenerator();
    }

    /**
     * Default answer source is intentionally empty: connecting it to a live agent or the golden-set
     * runner is a deployment decision. Every other part of the loop is wired and testable.
     */
    @Bean
    public AnswerSource feedbackAnswerSource() {
        return (userId, question) -> "";
    }

    @Bean
    public RegressionVerifier feedbackRegressionVerifier(AnswerSource source) {
        return new AssertionRegressionVerifier(source);
    }

    @Bean
    public RegressionRunner regressionRunner(
            EvalCaseStore store, RegressionVerifier verifier) {
        return new RegressionRunner(store, verifier);
    }

    @Bean
    public FeedbackGateService feedbackGateService(
            RegressionRunner runner,
            ConfigSnapshotProvider snapshots,
            FeatureGate featureGate) {
        return new FeedbackGateService(runner, snapshots, featureGate);
    }
}
