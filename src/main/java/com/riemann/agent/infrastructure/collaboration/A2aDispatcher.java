package com.riemann.agent.infrastructure.collaboration;

/** Dispatch seam for nodes that delegate to a remote A2A agent. */
@FunctionalInterface
public interface A2aDispatcher {

    NodeResult dispatch(String targetAgentId, String instruction);
}
