package com.riemann.agent.infrastructure.collaboration;

/** Budget-aware model selection: a heavy role is downgraded to a lighter tier if needed. */
public record CostPolicy(int budget, int lightCost, int standardCost, int heavyCost) {

    public CostPolicy {
        if (budget <= 0) {
            throw new IllegalArgumentException("budget must be greater than 0");
        }
        if (lightCost <= 0 || standardCost <= 0 || heavyCost <= 0) {
            throw new IllegalArgumentException("tier costs must be greater than 0");
        }
    }

    public static CostPolicy standard(int budget) {
        return new CostPolicy(budget, 1, 3, 8);
    }

    public int cost(ModelTier tier) {
        return switch (tier) {
            case LIGHT -> lightCost;
            case STANDARD -> standardCost;
            case HEAVY -> heavyCost;
        };
    }

    /**
     * Picks the preferred tier for a role, degrading to LIGHT when the budget is tight. Throws
     * {@link BudgetExceededException} when even the cheapest tier cannot fit.
     */
    public ModelTier choose(AgentRole role, int spent) {
        ModelTier preferred = role.preferredTier();
        if ((long) spent + cost(preferred) <= budget) {
            return preferred;
        }
        if ((long) spent + cost(ModelTier.LIGHT) <= budget) {
            return ModelTier.LIGHT;
        }
        throw new BudgetExceededException(
                "Budget " + budget + " exhausted after spending " + spent);
    }
}
