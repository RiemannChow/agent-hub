package com.riemann.agent.infrastructure.feedback;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Bounded in-memory {@link EvalCaseStore}, keyed by user id. */
public class InMemoryEvalCaseStore implements EvalCaseStore {

    private final int capacityPerUser;
    private final Map<String, Deque<EvalCase>> byUser = new ConcurrentHashMap<>();

    public InMemoryEvalCaseStore(int capacityPerUser) {
        if (capacityPerUser <= 0) {
            throw new IllegalArgumentException("capacityPerUser must be greater than 0");
        }
        this.capacityPerUser = capacityPerUser;
    }

    @Override
    public void save(EvalCase evalCase) {
        Deque<EvalCase> cases =
                byUser.computeIfAbsent(evalCase.userId(), key -> new ArrayDeque<>());
        synchronized (cases) {
            cases.addLast(evalCase);
            while (cases.size() > capacityPerUser) {
                cases.removeFirst();
            }
        }
    }

    @Override
    public List<EvalCase> list(String userId) {
        Deque<EvalCase> cases = byUser.get(userId);
        if (cases == null) {
            return List.of();
        }
        synchronized (cases) {
            return List.copyOf(new ArrayList<>(cases));
        }
    }
}
