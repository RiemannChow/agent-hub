package com.riemann.agent.infrastructure.feedback;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** Turns a user correction into a deterministic regression case. */
public class EvalCaseGenerator {

    public EvalCase generate(UserFeedback feedback) {
        if (feedback == null) {
            throw new IllegalArgumentException("feedback is required");
        }
        Map<String, String> assertions = new LinkedHashMap<>();
        if (feedback.kind() == FeedbackKind.THUMBS_UP) {
            if (!feedback.observedAnswer().isBlank()) {
                assertions.put("answer_contains", feedback.observedAnswer());
            }
        } else {
            if (!feedback.expectedAnswer().isBlank()) {
                assertions.put("answer_contains", feedback.expectedAnswer());
            }
            if (!feedback.observedAnswer().isBlank()
                    && !feedback.observedAnswer().equals(feedback.expectedAnswer())) {
                assertions.put("answer_not_contains", feedback.observedAnswer());
            }
        }
        return new EvalCase(
                "eval-" + feedback.id(),
                feedback.id(),
                feedback.userId(),
                feedback.question(),
                "feedback",
                assertions,
                !assertions.isEmpty(),
                feedback.configVersion(),
                Instant.now());
    }
}
