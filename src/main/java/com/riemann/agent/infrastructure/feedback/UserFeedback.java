package com.riemann.agent.infrastructure.feedback;

import java.time.Instant;

/** One production feedback signal attached to a run. */
public record UserFeedback(
        String id,
        String userId,
        String conversationId,
        String runId,
        FeedbackKind kind,
        String question,
        String expectedAnswer,
        String observedAnswer,
        String comment,
        String configVersion,
        Instant createdAt) {

    public UserFeedback {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("feedback id must not be blank");
        }
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("userId must not be blank");
        }
        if (kind == null) {
            throw new IllegalArgumentException("kind is required");
        }
        question = question == null ? "" : question;
        expectedAnswer = expectedAnswer == null ? "" : expectedAnswer;
        observedAnswer = observedAnswer == null ? "" : observedAnswer;
        comment = comment == null ? "" : comment;
        configVersion = configVersion == null ? "" : configVersion;
        createdAt = createdAt == null ? Instant.now() : createdAt;
    }
}
