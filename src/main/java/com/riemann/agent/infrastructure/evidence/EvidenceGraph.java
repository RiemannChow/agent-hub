package com.riemann.agent.infrastructure.evidence;

import java.time.Instant;
import java.util.List;

/** All evidence collected for one tool result inside a run. */
public record EvidenceGraph(
        String graphId,
        String runId,
        String userId,
        String question,
        String toolName,
        List<EvidenceRef> refs,
        Instant createdAt) {

    public EvidenceGraph {
        if (graphId == null || graphId.isBlank()) {
            throw new IllegalArgumentException("graphId must not be blank");
        }
        if (runId == null || runId.isBlank()) {
            throw new IllegalArgumentException("runId must not be blank");
        }
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("userId must not be blank");
        }
        question = question == null ? "" : question;
        toolName = toolName == null ? "" : toolName;
        refs = refs == null ? List.of() : List.copyOf(refs);
        createdAt = createdAt == null ? Instant.now() : createdAt;
    }
}
