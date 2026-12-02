package com.riemann.agent.infrastructure.collaboration;

/** Model class used for a node, with its relative cost weight. */
public enum ModelTier {

    LIGHT(1),
    STANDARD(3),
    HEAVY(8);

    private final int weight;

    ModelTier(int weight) {
        this.weight = weight;
    }

    public int weight() {
        return weight;
    }
}
