package com.riemann.agent.infrastructure.collaboration;

/** Lifecycle of one DAG node. */
public enum NodeState {
    PENDING,
    RUNNING,
    SUCCEEDED,
    FAILED,
    SKIPPED
}
