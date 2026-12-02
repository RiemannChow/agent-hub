package com.riemann.agent.infrastructure.collaboration;

/** Outcome of one node execution attempt. */
public record NodeResult(boolean ok, String output, String error) {

    public static NodeResult success(String output) {
        return new NodeResult(true, output == null ? "" : output, null);
    }

    public static NodeResult failure(String error) {
        return new NodeResult(false, "", error == null ? "unknown error" : error);
    }

    /** Value used by no-progress detection; retries with the same text make no progress. */
    public String comparable() {
        return ok ? output : error;
    }
}
