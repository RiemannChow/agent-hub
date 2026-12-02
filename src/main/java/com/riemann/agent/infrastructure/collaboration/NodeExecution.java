package com.riemann.agent.infrastructure.collaboration;

/** Recorded outcome of one node in a run. */
public record NodeExecution(
        String nodeId,
        AgentRole role,
        ModelTier tier,
        NodeState state,
        String output,
        int attempts,
        int costUnits) {

    public NodeExecution {
        output = output == null ? "" : output;
    }
}
