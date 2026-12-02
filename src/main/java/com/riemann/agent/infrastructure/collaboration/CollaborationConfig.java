package com.riemann.agent.infrastructure.collaboration;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the collaboration runtime with injectable execution seams. */
@Configuration
public class CollaborationConfig {

    @Value("${agent.collaboration.budget:100}")
    private int budget;

    @Bean
    public DagStore collaborationDagStore() {
        return new InMemoryDagStore();
    }

    @Bean
    public NodeExecutor collaborationNodeExecutor() {
        return (node, tier, upstream) ->
                NodeResult.success("executed " + node.id() + " with " + tier);
    }

    @Bean
    public A2aDispatcher collaborationA2aDispatcher() {
        return (agentId, instruction) ->
                NodeResult.failure("A2A target is not configured: " + agentId);
    }

    @Bean
    public CostPolicy collaborationCostPolicy() {
        return CostPolicy.standard(budget);
    }

    @Bean
    public CollaborationRuntime collaborationRuntime(
            DagStore store,
            NodeExecutor executor,
            A2aDispatcher dispatcher,
            CostPolicy costPolicy) {
        return new CollaborationRuntime(store, executor, dispatcher, costPolicy);
    }
}
