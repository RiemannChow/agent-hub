package com.riemann.agent.infrastructure.collaboration;

/** Raised when a node cannot be scheduled within the remaining run budget. */
public class BudgetExceededException extends RuntimeException {

    public BudgetExceededException(String message) {
        super(message);
    }
}
