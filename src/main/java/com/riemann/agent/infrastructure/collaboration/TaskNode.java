package com.riemann.agent.infrastructure.collaboration;

import java.util.List;

/** One atom of work in a collaboration DAG. */
public record TaskNode(
        String id,
        AgentRole role,
        String instruction,
        List<String> dependsOn,
        int maxAttempts,
        String targetAgentId) {

    public TaskNode {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("node id must not be blank");
        }
        if (role == null) {
            throw new IllegalArgumentException("role is required");
        }
        if (instruction == null || instruction.isBlank()) {
            throw new IllegalArgumentException("instruction must not be blank");
        }
        dependsOn = dependsOn == null ? List.of() : List.copyOf(dependsOn);
        if (maxAttempts < 1) {
            maxAttempts = 1;
        }
        targetAgentId = targetAgentId == null ? "" : targetAgentId;
    }

    public static TaskNode of(String id, AgentRole role, String instruction, List<String> dependsOn) {
        return new TaskNode(id, role, instruction, dependsOn, 1, "");
    }
}
