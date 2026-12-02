package com.riemann.agent.infrastructure.collaboration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class CollaborationRuntimeTest {

    private static TaskDag dag() {
        return new TaskDag(
                "d1",
                "u1",
                "what changed",
                List.of(
                        TaskNode.of("critic", AgentRole.CRITIC, "check", List.of("sql")),
                        TaskNode.of("plan", AgentRole.PLANNER, "plan", List.of()),
                        TaskNode.of("sql", AgentRole.SQL_SPECIALIST, "query", List.of("plan"))));
    }

    @Test
    void executesInTopologicalOrderWithRoleBasedTiersAndCost() {
        List<String> calls = new ArrayList<>();
        NodeExecutor executor =
                (node, tier, upstream) -> {
                    calls.add(node.id() + ":" + tier);
                    return NodeResult.success(node.id() + "-done");
                };
        CollaborationRuntime runtime =
                new CollaborationRuntime(
                        new InMemoryDagStore(),
                        executor,
                        (agentId, instruction) -> NodeResult.failure("disabled"),
                        CostPolicy.standard(100));

        assertEquals(DagState.PENDING, runtime.submit(dag()).state());
        DagRun run = runtime.run("d1:run", "u1");

        assertEquals(DagState.SUCCEEDED, run.state());
        assertEquals(FailureReason.NONE, run.failureReason());
        assertEquals(12, run.costUnits());
        assertTrue(calls.indexOf("plan:STANDARD") < calls.indexOf("sql:LIGHT"));
        assertTrue(calls.indexOf("sql:LIGHT") < calls.indexOf("critic:HEAVY"));
        assertEquals("sql-done", run.nodes().get("sql").output());
    }

    @Test
    void resumeSkipsNodesThatAlreadySucceeded() {
        AtomicInteger failures = new AtomicInteger(1);
        AtomicInteger sqlCalls = new AtomicInteger();
        NodeExecutor executor =
                (node, tier, upstream) -> {
                    if (node.id().equals("sql")) {
                        sqlCalls.incrementAndGet();
                        return failures.getAndDecrement() > 0
                                ? NodeResult.failure("temporary")
                                : NodeResult.success(node.id() + "-done");
                    }
                    return NodeResult.success(node.id() + "-done");
                };
        CollaborationRuntime runtime =
                new CollaborationRuntime(
                        new InMemoryDagStore(),
                        executor,
                        (agentId, instruction) -> NodeResult.failure("disabled"),
                        CostPolicy.standard(100));
        runtime.submit(dag());

        DagRun failed = runtime.run("d1:run", "u1");
        assertEquals(DagState.FAILED, failed.state());
        assertEquals(FailureReason.NODE_FAILED, failed.failureReason());
        assertEquals(NodeState.SKIPPED, failed.nodes().get("critic").state());

        DagRun resumed = runtime.resume("d1:run", "u1");

        assertEquals(DagState.SUCCEEDED, resumed.state());
        assertEquals(NodeState.SUCCEEDED, resumed.nodes().get("plan").state());
        assertEquals(2, sqlCalls.get());
        assertEquals(1, resumed.nodes().get("sql").attempts());
        assertTrue(resumed.costUnits() > failed.costUnits());
    }

    @Test
    void identicalRetriesStopWithNoProgress() {
        NodeExecutor executor = (node, tier, upstream) -> NodeResult.failure("same failure");
        CollaborationRuntime runtime =
                new CollaborationRuntime(
                        new InMemoryDagStore(),
                        executor,
                        (agentId, instruction) -> NodeResult.failure("disabled"),
                        CostPolicy.standard(100));
        runtime.submit(
                new TaskDag(
                        "d2",
                        "u1",
                        "q",
                        List.of(
                                new TaskNode(
                                        "sql",
                                        AgentRole.SQL_SPECIALIST,
                                        "query",
                                        List.of(),
                                        4,
                                        ""))));

        DagRun run = runtime.run("d2:run", "u1");

        assertEquals(DagState.FAILED, run.state());
        assertEquals(FailureReason.NO_PROGRESS, run.failureReason());
        assertEquals(2, run.nodes().get("sql").attempts());
    }

    @Test
    void delegatesRemoteNodesThroughA2AAndRejectsInvalidDags() {
        NodeExecutor executor = (node, tier, upstream) -> NodeResult.success("local");
        CollaborationRuntime runtime =
                new CollaborationRuntime(
                        new InMemoryDagStore(),
                        executor,
                        (agentId, instruction) -> NodeResult.success("remote:" + agentId),
                        CostPolicy.standard(100));
        runtime.submit(
                new TaskDag(
                        "d3",
                        "u1",
                        "q",
                        List.of(
                                new TaskNode(
                                        "ext",
                                        AgentRole.A2A_DELEGATE,
                                        "ask peer",
                                        List.of(),
                                        1,
                                        "peer-a"))));

        DagRun run = runtime.run("d3:run", "u1");

        assertEquals(DagState.SUCCEEDED, run.state());
        assertEquals("remote:peer-a", run.nodes().get("ext").output());
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        runtime.submit(
                                new TaskDag(
                                        "cycle",
                                        "u1",
                                        "q",
                                        List.of(
                                                TaskNode.of("a", AgentRole.PLANNER, "a", List.of("b")),
                                                TaskNode.of("b", AgentRole.CRITIC, "b", List.of("a"))))));
        assertThrows(IllegalArgumentException.class, () -> runtime.run("d3:run", "someone-else"));
    }
}
