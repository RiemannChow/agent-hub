package com.riemann.agent.infrastructure.collaboration;

/** Role of one node in a collaboration DAG. */
public enum AgentRole {

    PLANNER("decompose the question", ModelTier.STANDARD),
    SQL_SPECIALIST("query and verify data", ModelTier.LIGHT),
    CRITIC("challenge the draft answer", ModelTier.HEAVY),
    A2A_DELEGATE("delegate to a remote agent", ModelTier.STANDARD);

    private final String description;
    private final ModelTier preferredTier;

    AgentRole(String description, ModelTier preferredTier) {
        this.description = description;
        this.preferredTier = preferredTier;
    }

    public String description() {
        return description;
    }

    /** Model tier that best fits this role before budget adjustments. */
    public ModelTier preferredTier() {
        return preferredTier;
    }

    public boolean remote() {
        return this == A2A_DELEGATE;
    }
}
