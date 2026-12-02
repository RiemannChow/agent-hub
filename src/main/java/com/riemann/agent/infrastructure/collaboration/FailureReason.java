package com.riemann.agent.infrastructure.collaboration;

/** Why a collaboration run stopped. */
public enum FailureReason {
    NONE,
    NODE_FAILED,
    NO_PROGRESS,
    BUDGET_EXHAUSTED,
    INVALID_DAG
}
