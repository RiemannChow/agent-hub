package com.riemann.agent.infrastructure.collaboration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class CollaborationCheckpointTest {

    private final DagStore store = new InMemoryDagStore();

    private static TaskDag dag(String user) {
        return new TaskDag(
                "d",
                user,
                "question",
                List.of(
                        TaskNode.of("plan", AgentRole.PLANNER, "plan", List.of()),
                        TaskNode.of("query", AgentRole.SQL_SPECIALIST, "query", List.of("plan")),
                        TaskNode.of("review", AgentRole.CRITIC, "review", List.of("query"))));
    }

    private CollaborationRuntime runtime(NodeExecutor executor) {
        return new CollaborationRuntime(
                store,
                executor,
                (agent, instruction) -> NodeResult.failure("unused"),
                CostPolicy.standard(100));
    }

    @Test
    void interruptedRunRetainsCompletedWorkAndChargesTheFailedCall() {
        AtomicInteger planCalls = new AtomicInteger();
        AtomicInteger queryCalls = new AtomicInteger();
        var failure = new IllegalStateException("executor unavailable");
        var runtime =
                runtime(
                        (node, tier, upstream) -> {
                            if (node.id().equals("plan")) {
                                planCalls.incrementAndGet();
                                return NodeResult.success("original plan");
                            }
                            if (node.id().equals("query")) {
                                if (queryCalls.incrementAndGet() == 1) {
                                    throw failure;
                                }
                                assertEquals("plan: original plan\n", upstream);
                            }
                            return NodeResult.success("ok");
                        });
        runtime.submit(dag("u"));

        assertSame(
                failure,
                assertThrows(IllegalStateException.class, () -> runtime.run("d:run", "u")));
        DagRun failed = runtime.view("d:run", "u");
        assertEquals(DagState.FAILED, failed.state());
        assertEquals(FailureReason.NODE_FAILED, failed.failureReason());
        assertEquals(4, failed.costUnits());
        assertEquals(NodeState.SUCCEEDED, failed.nodes().get("plan").state());
        assertEquals(NodeState.FAILED, failed.nodes().get("query").state());
        assertEquals(NodeState.SKIPPED, failed.nodes().get("review").state());

        DagRun resumed = runtime.resume("d:run", "u");
        assertEquals(DagState.SUCCEEDED, resumed.state());
        assertEquals(13, resumed.costUnits());
        assertEquals(1, planCalls.get());
        assertEquals(2, queryCalls.get());
    }

    @Test
    void interruptedRemoteAttemptCannotSpendTheBudgetAgainOnResume() {
        AtomicInteger calls = new AtomicInteger();
        var runtime =
                new CollaborationRuntime(
                        store,
                        (node, tier, upstream) -> NodeResult.success("unused"),
                        (agent, instruction) -> {
                            calls.incrementAndGet();
                            throw new IllegalStateException("dispatch interrupted");
                        },
                        CostPolicy.standard(3));
        var remote = new TaskNode("peer", AgentRole.A2A_DELEGATE, "ask", List.of(), 2, "other");
        runtime.submit(new TaskDag("d", "u", "question", List.of(remote)));

        assertThrows(IllegalStateException.class, () -> runtime.run("d:run", "u"));
        assertEquals(3, runtime.view("d:run", "u").costUnits());
        DagRun resumed = runtime.resume("d:run", "u");
        assertEquals(FailureReason.BUDGET_EXHAUSTED, resumed.failureReason());
        assertEquals(1, calls.get());
    }

    @Test
    @Timeout(10)
    void overlappingRequestsObserveProgressWithoutRepeatingOrResettingWork() throws Exception {
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var queryCalls = new AtomicInteger();
        var runtime =
                runtime(
                        (node, tier, upstream) -> {
                            if (node.id().equals("query") && queryCalls.incrementAndGet() == 1) {
                                started.countDown();
                                try {
                                    assertTrue(release.await(5, TimeUnit.SECONDS));
                                } catch (InterruptedException e) {
                                    Thread.currentThread().interrupt();
                                    throw new AssertionError(e);
                                }
                            }
                            return NodeResult.success("done");
                        });
        runtime.submit(dag("u"));
        runtime.submit(dag("other"));

        try (var pool = Executors.newSingleThreadExecutor()) {
            var first = pool.submit(() -> runtime.run("d:run", "u"));
            try {
                assertTrue(started.await(5, TimeUnit.SECONDS));
                DagRun active = runtime.view("d:run", "u");
                assertEquals(active, runtime.resume("d:run", "u"));
                assertEquals(active, runtime.run("d:run", "u"));
                assertEquals(1, queryCalls.get());
                assertEquals(DagState.RUNNING, active.state());
                assertEquals(NodeState.SUCCEEDED, active.nodes().get("plan").state());
                assertEquals(NodeState.RUNNING, active.nodes().get("query").state());
                assertEquals(4, active.costUnits());
                assertThrows(IllegalArgumentException.class, () -> runtime.submit(dag("u")));
                assertEquals(DagState.SUCCEEDED, runtime.run("d:run", "other").state());
            } finally {
                release.countDown();
            }
            assertEquals(DagState.SUCCEEDED, first.get(5, TimeUnit.SECONDS).state());
        }
        assertEquals(2, queryCalls.get());
        assertEquals(12, runtime.view("d:run", "u").costUnits());
    }
}
