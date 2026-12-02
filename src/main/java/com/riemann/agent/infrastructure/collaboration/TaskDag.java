package com.riemann.agent.infrastructure.collaboration;

import java.util.List;

/** User-scoped DAG submitted to the collaboration runtime. */
public record TaskDag(String id, String userId, String question, List<TaskNode> nodes) {

    public TaskDag {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("dag id must not be blank");
        }
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("userId must not be blank");
        }
        question = question == null ? "" : question;
        nodes = nodes == null ? List.of() : List.copyOf(nodes);
    }
}
