package com.riemann.agent.infrastructure.feedback;

/** Seam that re-answers a feedback question during regression replay. */
@FunctionalInterface
public interface AnswerSource {

    String answer(String userId, String question);
}
