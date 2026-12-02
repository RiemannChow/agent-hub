package com.riemann.agent.infrastructure.feedback;

/** Verifier for one eval case; implementations can delegate to the golden-set runner. */
@FunctionalInterface
public interface RegressionVerifier {

    RegressionResult verify(EvalCase evalCase);
}
