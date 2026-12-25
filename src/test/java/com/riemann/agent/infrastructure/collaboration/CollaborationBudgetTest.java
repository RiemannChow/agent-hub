package com.riemann.agent.infrastructure.collaboration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class CollaborationBudgetTest {

    private static CollaborationRuntime runtime(
            int budget, NodeExecutor executor, TaskNode... nodes) {
        var runtime =
                new CollaborationRuntime(
                        new InMemoryDagStore(),
                        executor,
                        (agent, instruction) -> NodeResult.failure("unused"),
                        CostPolicy.standard(budget));
        runtime.submit(new TaskDag("dag", "user", "question", List.of(nodes)));
        return runtime;
    }

    private static TaskNode critic(int attempts) {
        return new TaskNode("critic", AgentRole.CRITIC, "review", List.of(), attempts, "");
    }

    @Test
    void retryUsesRemainingBudgetAndReportsActualCost() {
        List<ModelTier> tiers = new ArrayList<>();
        var runtime =
                runtime(
                        9,
                        (node, tier, input) -> {
                            tiers.add(tier);
                            return tiers.size() == 1
                                    ? NodeResult.failure("temporary")
                                    : NodeResult.success("done");
                        },
                        critic(2));

        DagRun run = runtime.run("dag:run", "user");

        assertEquals(List.of(ModelTier.HEAVY, ModelTier.LIGHT), tiers);
        assertEquals(DagState.SUCCEEDED, run.state());
        assertEquals(9, run.costUnits());
        NodeExecution execution = run.nodes().get("critic");
        assertEquals(2, execution.attempts());
        assertEquals(9, execution.costUnits());
        assertEquals(ModelTier.LIGHT, execution.tier());
    }

    @Test
    void exhaustedRetryDoesNotDispatchOrLoseItsLastFailureOnResume() {
        AtomicInteger calls = new AtomicInteger();
        var runtime =
                runtime(
                        8,
                        (node, tier, input) -> {
                            calls.incrementAndGet();
                            return NodeResult.failure("temporary");
                        },
                        critic(3),
                        TaskNode.of("report", AgentRole.PLANNER, "report", List.of("critic")));

        DagRun run = runtime.run("dag:run", "user");

        assertEquals(1, calls.get());
        assertEquals(DagState.FAILED, run.state());
        assertEquals(FailureReason.BUDGET_EXHAUSTED, run.failureReason());
        assertEquals(8, run.costUnits());
        assertEquals(
                new NodeExecution(
                        "critic",
                        AgentRole.CRITIC,
                        ModelTier.HEAVY,
                        NodeState.FAILED,
                        "temporary",
                        1,
                        8),
                run.nodes().get("critic"));
        assertEquals(NodeState.SKIPPED, run.nodes().get("report").state());

        DagRun resumed = runtime.resume("dag:run", "user");
        assertEquals(run.nodes().get("critic"), resumed.nodes().get("critic"));
        assertEquals(8, resumed.costUnits());
        assertEquals(1, calls.get());
    }

    @Test
    void nodeBlockedBeforeItsFirstAttemptIsVisibleAsSkipped() {
        var runtime =
                runtime(
                        1,
                        (node, tier, input) -> NodeResult.success("done"),
                        TaskNode.of("sql", AgentRole.SQL_SPECIALIST, "query", List.of()),
                        critic(1));

        DagRun run = runtime.run("dag:run", "user");

        assertEquals(FailureReason.BUDGET_EXHAUSTED, run.failureReason());
        assertEquals(1, run.costUnits());
        assertEquals(2, run.nodes().size());
        assertEquals(NodeState.SUCCEEDED, run.nodes().get("sql").state());
        assertEquals(NodeState.SKIPPED, run.nodes().get("critic").state());
        assertEquals(0, run.nodes().get("critic").attempts());
        assertEquals(0, run.nodes().get("critic").costUnits());
    }

    @Test
    void remoteRetriesStopBeforeAnUnaffordableDispatch() {
        AtomicInteger calls = new AtomicInteger();
        var runtime =
                new CollaborationRuntime(
                        new InMemoryDagStore(),
                        (node, tier, input) -> NodeResult.success("unused"),
                        (agent, instruction) ->
                                NodeResult.failure("failure " + calls.incrementAndGet()),
                        CostPolicy.standard(4));
        var remote = new TaskNode("peer", AgentRole.A2A_DELEGATE, "ask", List.of(), 5, "agent");
        runtime.submit(new TaskDag("dag", "user", "question", List.of(remote)));

        DagRun run = runtime.run("dag:run", "user");

        assertEquals(2, calls.get());
        assertEquals(FailureReason.BUDGET_EXHAUSTED, run.failureReason());
        assertEquals(4, run.costUnits());
        assertEquals(4, run.nodes().get("peer").costUnits());
    }

    @Test
    void successfulRetryWinsEvenWhenItsOutputMatchesThePreviousError() {
        AtomicInteger calls = new AtomicInteger();
        var runtime =
                runtime(
                        16,
                        (node, tier, input) ->
                                calls.incrementAndGet() == 1
                                        ? NodeResult.failure("pending")
                                        : NodeResult.success("pending"),
                        critic(2));

        DagRun run = runtime.run("dag:run", "user");

        assertEquals(DagState.SUCCEEDED, run.state());
        assertEquals(FailureReason.NONE, run.failureReason());
        assertEquals(16, run.costUnits());
    }

    @Test
    void tierSelectionCannotOverflowNearTheIntegerLimit() {
        CostPolicy policy = CostPolicy.standard(Integer.MAX_VALUE);
        assertEquals(ModelTier.LIGHT, policy.choose(AgentRole.CRITIC, Integer.MAX_VALUE - 1));
        assertThrows(
                BudgetExceededException.class,
                () -> policy.choose(AgentRole.PLANNER, Integer.MAX_VALUE));
    }
}
