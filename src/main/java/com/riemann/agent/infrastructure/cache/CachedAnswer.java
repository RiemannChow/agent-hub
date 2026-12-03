package com.riemann.agent.infrastructure.cache;

import java.time.Instant;
import java.util.List;

/** One cached answer keyed by semantic vector plus three version dimensions. */
public record CachedAnswer(
        String id,
        String userId,
        String question,
        SemanticVector vector,
        CacheDimensions dimensions,
        String answer,
        EvidenceCard evidenceCard,
        Instant createdAt,
        int hitCount) {

    public CachedAnswer {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("id must not be blank");
        }
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("userId must not be blank");
        }
        if (vector == null || dimensions == null) {
            throw new IllegalArgumentException("vector and dimensions are required");
        }
        question = question == null ? "" : question;
        answer = answer == null ? "" : answer;
        evidenceCard = evidenceCard == null ? new EvidenceCard("", List.of(), List.of(), "") : evidenceCard;
        createdAt = createdAt == null ? Instant.now() : createdAt;
    }

    public CachedAnswer withHit() {
        return new CachedAnswer(
                id, userId, question, vector, dimensions, answer, evidenceCard, createdAt, hitCount + 1);
    }
}
