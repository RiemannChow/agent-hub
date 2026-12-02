package com.riemann.agent.infrastructure.feedback;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Replays all enabled feedback cases for a user. */
public class RegressionRunner {

    private final EvalCaseStore store;
    private final RegressionVerifier verifier;

    public RegressionRunner(EvalCaseStore store, RegressionVerifier verifier) {
        this.store = store;
        this.verifier = verifier;
    }

    public RegressionReport run(String userId, String configVersion) {
        List<RegressionResult> results = new ArrayList<>();
        int passed = 0;
        for (EvalCase evalCase : store.list(userId)) {
            if (!evalCase.enabled()) {
                continue;
            }
            RegressionResult result = verifier.verify(evalCase);
            results.add(result);
            if (result.passed()) {
                passed++;
            }
        }
        return new RegressionReport(
                configVersion,
                passed,
                results.size() - passed,
                results,
                Instant.now());
    }
}
