package com.riemann.agent.infrastructure.collaboration;

/** Executes one local node with the model tier chosen by the cost policy. */
@FunctionalInterface
public interface NodeExecutor {

    NodeResult execute(TaskNode node, ModelTier tier, String upstreamOutput);
}
