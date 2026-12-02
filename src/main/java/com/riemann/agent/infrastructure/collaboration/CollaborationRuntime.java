package com.riemann.agent.infrastructure.collaboration;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Small DAG runtime for role-specialised sub-agents.
 *
 * <p>It is an SPI-level foundation slice, not a replacement for the ReAct loop: nodes are executed
 * through injectable {@link NodeExecutor} / {@link A2aDispatcher} seams, the run state is persisted
 * after every node so {@link #resume} can continue, and a cost policy decides which model tier a
 * role actually gets.
 */
public class CollaborationRuntime {

    private final DagStore store;
    private final NodeExecutor executor;
    private final A2aDispatcher dispatcher;
    private final CostPolicy costPolicy;

    public CollaborationRuntime(
            DagStore store,
            NodeExecutor executor,
            A2aDispatcher dispatcher,
            CostPolicy costPolicy) {
        this.store = store;
        this.executor = executor;
        this.dispatcher = dispatcher;
        this.costPolicy = costPolicy;
    }

    /** Validates the DAG and creates a pending run. */
    public DagRun submit(TaskDag dag) {
        if (dag == null) {
            throw new IllegalArgumentException("dag is required");
        }
        topological(dag);
        DagRun run =
                new DagRun(
                        dag.id() + ":run",
                        dag.id(),
                        dag.userId(),
                        DagState.PENDING,
                        Map.of(),
                        0,
                        FailureReason.NONE,
                        Instant.now());
        store.saveDag(dag);
        store.save(run);
        return run;
    }

    /** Read-only view; unlike {@link #run} it does not advance the state machine. */
    public DagRun view(String runId, String userId) {
        return store.find(runId, userId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown run: " + runId));
    }

    public DagRun run(String runId, String userId) {
        return advance(runId, userId);
    }

    /** Continues a run, skipping nodes that already succeeded. */
    public DagRun resume(String runId, String userId) {
        return advance(runId, userId);
    }

    private DagRun advance(String runId, String userId) {
        DagRun run =
                store.find(runId, userId)
                        .orElseThrow(
                                () -> new IllegalArgumentException("Unknown run: " + runId));
        TaskDag dag =
                store.findDag(run.dagId(), userId)
                        .orElseThrow(
                                () -> new IllegalArgumentException("Unknown dag: " + run.dagId()));
        List<TaskNode> order = topological(dag);
        Map<String, NodeExecution> executions = new LinkedHashMap<>(run.nodes());
        int spent = run.costUnits();
        DagState state = DagState.RUNNING;
        FailureReason failure = FailureReason.NONE;

        for (int index = 0; index < order.size(); index++) {
            TaskNode node = order.get(index);
            NodeExecution existing = executions.get(node.id());
            if (existing != null && existing.state() == NodeState.SUCCEEDED) {
                continue;
            }
            List<String> unsatisfied =
                    node.dependsOn().stream()
                            .filter(dependency -> !succeeded(executions, dependency))
                            .toList();
            if (!unsatisfied.isEmpty()) {
                executions.put(
                        node.id(),
                        new NodeExecution(
                                node.id(),
                                node.role(),
                                null,
                                NodeState.SKIPPED,
                                "dependencies not satisfied: " + unsatisfied,
                                0,
                                0));
                continue;
            }

            ModelTier tier;
            try {
                tier = costPolicy.choose(node.role(), spent);
            } catch (BudgetExceededException ex) {
                failure = FailureReason.BUDGET_EXHAUSTED;
                state = DagState.FAILED;
                skipRemaining(order, index, executions, ex.getMessage());
                break;
            }

            String upstream = upstreamOutput(executions, node);
            NoProgressDetector detector = new NoProgressDetector();
            NodeResult result = NodeResult.failure("node did not execute");
            int attempts = 0;
            for (int attempt = 0; attempt < node.maxAttempts(); attempt++) {
                attempts++;
                result = execute(node, tier, upstream);
                if (detector.observe(node.id(), result.comparable())) {
                    failure = FailureReason.NO_PROGRESS;
                    break;
                }
                if (result.ok()) {
                    break;
                }
            }
            int cost = costPolicy.cost(tier) * attempts;
            spent += cost;
            NodeState nodeState = result.ok() ? NodeState.SUCCEEDED : NodeState.FAILED;
            executions.put(
                    node.id(),
                    new NodeExecution(
                            node.id(),
                            node.role(),
                            tier,
                            nodeState,
                            result.ok() ? result.output() : result.error(),
                            attempts,
                            cost));
            if (failure != FailureReason.NONE || !result.ok()) {
                if (failure == FailureReason.NONE) {
                    failure = FailureReason.NODE_FAILED;
                }
                state = DagState.FAILED;
                skipRemaining(order, index, executions, "upstream node failed");
                break;
            }
        }

        if (state != DagState.FAILED) {
            state = DagState.SUCCEEDED;
        }
        DagRun updated = run.finished(state, spent, failure, executions);
        store.save(updated);
        return updated;
    }

    private NodeResult execute(TaskNode node, ModelTier tier, String upstream) {
        if (node.role().remote()) {
            if (node.targetAgentId().isBlank()) {
                return NodeResult.failure("targetAgentId is required for A2A delegation");
            }
            return dispatcher.dispatch(node.targetAgentId(), node.instruction());
        }
        return executor.execute(node, tier, upstream);
    }

    private static boolean succeeded(Map<String, NodeExecution> executions, String nodeId) {
        NodeExecution execution = executions.get(nodeId);
        return execution != null && execution.state() == NodeState.SUCCEEDED;
    }

    private static String upstreamOutput(Map<String, NodeExecution> executions, TaskNode node) {
        StringBuilder builder = new StringBuilder();
        for (String dependency : node.dependsOn()) {
            NodeExecution execution = executions.get(dependency);
            if (execution != null) {
                builder.append(dependency).append(": ").append(execution.output()).append('\n');
            }
        }
        String text = builder.toString();
        return text.length() > 2000 ? text.substring(0, 2000) : text;
    }

    private static void skipRemaining(
            List<TaskNode> order,
            int failedIndex,
            Map<String, NodeExecution> executions,
            String reason) {
        for (int i = failedIndex + 1; i < order.size(); i++) {
            TaskNode node = order.get(i);
            if (!succeeded(executions, node.id())) {
                executions.put(
                        node.id(),
                        new NodeExecution(
                                node.id(), node.role(), null, NodeState.SKIPPED, reason, 0, 0));
            }
        }
    }

    /** Depth-first ordering with cycle and dangling-dependency validation. */
    private static List<TaskNode> topological(TaskDag dag) {
        Map<String, TaskNode> byId = new LinkedHashMap<>();
        for (TaskNode node : dag.nodes()) {
            if (byId.putIfAbsent(node.id(), node) != null) {
                throw new IllegalArgumentException("Duplicate node id: " + node.id());
            }
        }
        for (TaskNode node : dag.nodes()) {
            if (node.dependsOn().contains(node.id())) {
                throw new IllegalArgumentException("Node cannot depend on itself: " + node.id());
            }
            for (String dependency : node.dependsOn()) {
                if (!byId.containsKey(dependency)) {
                    throw new IllegalArgumentException(
                            "Unknown dependency " + dependency + " for node " + node.id());
                }
            }
        }
        Set<String> visiting = new HashSet<>();
        Set<String> visited = new HashSet<>();
        List<TaskNode> order = new ArrayList<>();
        for (TaskNode node : dag.nodes()) {
            visit(node, byId, visiting, visited, order);
        }
        return List.copyOf(order);
    }

    private static void visit(
            TaskNode node,
            Map<String, TaskNode> byId,
            Set<String> visiting,
            Set<String> visited,
            List<TaskNode> order) {
        if (visited.contains(node.id())) {
            return;
        }
        if (!visiting.add(node.id())) {
            throw new IllegalArgumentException("Cycle detected at node: " + node.id());
        }
        for (String dependency : node.dependsOn()) {
            visit(byId.get(dependency), byId, visiting, visited, order);
        }
        visiting.remove(node.id());
        visited.add(node.id());
        order.add(node);
    }
}
