package com.riemann.agent.infrastructure.feedback;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.riemann.agent.infrastructure.configuration.ConfigSnapshot;
import com.riemann.agent.infrastructure.configuration.FeatureDecision;
import java.util.Map;
import org.junit.jupiter.api.Test;

class FeedbackAsTestTest {

    private UserFeedback feedback(String id, String userId, FeedbackKind kind) {
        return new UserFeedback(
                id,
                userId,
                "conv-" + id,
                "run-" + id,
                kind,
                "how many books",
                "550",
                "240",
                "wrong count",
                "cfg-1",
                null);
    }

    @Test
    void correctionBecomesADeterministicEvalCase() {
        EvalCase evalCase = new EvalCaseGenerator().generate(feedback("f1", "u1", FeedbackKind.CORRECTION));

        assertEquals("eval-f1", evalCase.id());
        assertEquals("f1", evalCase.sourceFeedbackId());
        assertEquals("550", evalCase.assertions().get("answer_contains"));
        assertEquals("240", evalCase.assertions().get("answer_not_contains"));
        assertTrue(evalCase.enabled());
    }

    @Test
    void regressionReportCountsAssertionsDeterministically() {
        EvalCaseStore store = new InMemoryEvalCaseStore(20);
        store.save(new EvalCaseGenerator().generate(feedback("f1", "u1", FeedbackKind.CORRECTION)));
        RegressionRunner runner =
                new RegressionRunner(
                        store,
                        new AssertionRegressionVerifier((userId, question) -> "550 books"));

        RegressionReport report = runner.run("u1", "cfg-2");

        assertEquals("cfg-2", report.configVersion());
        assertEquals(1, report.passedCount());
        assertEquals(0, report.failedCount());
        assertTrue(report.healthy(1));

        RegressionRunner broken =
                new RegressionRunner(
                        store,
                        new AssertionRegressionVerifier((userId, question) -> "240 books"));
        RegressionReport failing = broken.run("u1", "cfg-2");
        assertEquals(1, failing.failedCount());
        assertFalse(failing.healthy(1));
    }

    @Test
    void gateForcesRollbackWhenRegressionsCrossThreshold() {
        EvalCaseStore store = new InMemoryEvalCaseStore(20);
        store.save(new EvalCaseGenerator().generate(feedback("f1", "u1", FeedbackKind.CORRECTION)));
        RegressionRunner runner =
                new RegressionRunner(
                        store,
                        new AssertionRegressionVerifier((userId, question) -> "240 books"));
        FeedbackGateService gate =
                new FeedbackGateService(
                        runner,
                        () -> ConfigSnapshot.of("cfg-3", Map.of("agent.config.version", "cfg-3")),
                        (key, context, defaultValue) -> new FeatureDecision("true", "default"));

        FeedbackGateService.GateDecision decision = gate.evaluate("new-ranking", "u1", 1);

        assertFalse(decision.enabled());
        assertEquals("feedback-auto-rollback", decision.rule());
        assertEquals("cfg-3", decision.configVersion());
        assertEquals(1, gate.rollbacks("u1").size());
        assertTrue(gate.rollbacks("u2").isEmpty());
    }

    @Test
    void casesAreUserScopedAndEmptyFeedbackStaysDisabled() {
        EvalCaseStore store = new InMemoryEvalCaseStore(20);
        EvalCaseGenerator generator = new EvalCaseGenerator();
        store.save(generator.generate(feedback("f1", "u1", FeedbackKind.THUMBS_DOWN)));

        assertEquals(1, store.list("u1").size());
        assertTrue(store.list("u2").isEmpty());

        UserFeedback empty =
                new UserFeedback(
                        "f2", "u1", "conv", "run", FeedbackKind.THUMBS_DOWN, "q", "", "", "", "cfg", null);
        EvalCase evalCase = generator.generate(empty);
        assertFalse(evalCase.enabled());
        assertTrue(evalCase.assertions().isEmpty());
        assertThrows(
                IllegalArgumentException.class,
                () -> new FeedbackGateService(
                        new RegressionRunner(store, c -> null),
                        () -> ConfigSnapshot.of("cfg", Map.of()),
                        (key, context, defaultValue) -> new FeatureDecision("true", "default"))
                        .evaluate("flag", "u1", 0));
    }
}
