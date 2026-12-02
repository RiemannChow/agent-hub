package com.riemann.agent.infrastructure.feedback;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Evaluates the declarative assertions generated from feedback. */
public class AssertionRegressionVerifier implements RegressionVerifier {

    private final AnswerSource source;

    public AssertionRegressionVerifier(AnswerSource source) {
        this.source = source;
    }

    @Override
    public RegressionResult verify(EvalCase evalCase) {
        if (evalCase == null) {
            throw new IllegalArgumentException("evalCase is required");
        }
        String answer = source.answer(evalCase.userId(), evalCase.question());
        String safeAnswer = answer == null ? "" : answer;
        List<String> failed = new ArrayList<>();
        evalCase.assertions()
                .forEach(
                        (key, expected) -> {
                            switch (key) {
                                case "answer_contains" -> {
                                    if (!safeAnswer.contains(expected)) {
                                        failed.add("answer_contains:" + expected);
                                    }
                                }
                                case "answer_not_contains" -> {
                                    if (safeAnswer.contains(expected)) {
                                        failed.add("answer_not_contains:" + expected);
                                    }
                                }
                                default -> failed.add("unsupported_assertion:" + key);
                            }
                        });
        failed.sort(String::compareTo);
        return new RegressionResult(
                evalCase.id(), failed.isEmpty(), failed, safeAnswer, Instant.now());
    }
}
