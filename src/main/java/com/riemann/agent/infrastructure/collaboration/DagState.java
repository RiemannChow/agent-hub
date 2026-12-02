package com.riemann.agent.infrastructure.collaboration;

/** Lifecycle of a collaboration run. */
public enum DagState {
    PENDING,
    RUNNING,
    SUCCEEDED,
    FAILED
}
