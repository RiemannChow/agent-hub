package com.riemann.agent.infrastructure.collaboration;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** Immutable view of a collaboration run, updated after each node. */
public record DagRun(
        String runId,
        String dagId,
        String userId,
        DagState state,
        Map<String, NodeExecution> nodes,
        int costUnits,
        FailureReason failureReason,
        Instant updatedAt) {

    public DagRun {
        nodes = nodes == null ? Map.of() : Map.copyOf(nodes);
        state = state == null ? DagState.PENDING : state;
        failureReason = failureReason == null ? FailureReason.NONE : failureReason;
        updatedAt = updatedAt == null ? Instant.now() : updatedAt;
    }

    public DagRun withState(DagState next) {
        return new DagRun(
                runId, dagId, userId, next, nodes, costUnits, failureReason, Instant.now());
    }

    public DagRun withNode(String nodeId, NodeExecution execution) {
        Map<String, NodeExecution> next = new LinkedHashMap<>(nodes);
        next.put(nodeId, execution);
        return new DagRun(
                runId, dagId, userId, state, next, costUnits, failureReason, Instant.now());
    }

    DagRun running(int totalCost, Map<String, NodeExecution> allNodes) {
        return new DagRun(
                runId,
                dagId,
                userId,
                DagState.RUNNING,
                allNodes,
                totalCost,
                FailureReason.NONE,
                Instant.now());
    }

    public DagRun finished(
            DagState next,
            int totalCost,
            FailureReason reason,
            Map<String, NodeExecution> allNodes) {
        return new DagRun(runId, dagId, userId, next, allNodes, totalCost, reason, Instant.now());
    }
}
