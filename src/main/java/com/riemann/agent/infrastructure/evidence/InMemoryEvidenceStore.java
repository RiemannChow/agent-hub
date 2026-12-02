package com.riemann.agent.infrastructure.evidence;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Bounded in-memory evidence store; a DB implementation can replace it behind the same SPI. */
public class InMemoryEvidenceStore implements EvidenceStore {

    private final int capacityPerUser;
    private final Map<String, Deque<EvidenceGraph>> graphs = new ConcurrentHashMap<>();

    public InMemoryEvidenceStore(int capacityPerUser) {
        if (capacityPerUser <= 0) {
            throw new IllegalArgumentException("capacityPerUser must be greater than 0");
        }
        this.capacityPerUser = capacityPerUser;
    }

    @Override
    public void save(EvidenceGraph graph) {
        Deque<EvidenceGraph> history =
                graphs.computeIfAbsent(graph.userId(), key -> new ArrayDeque<>());
        synchronized (history) {
            history.removeIf(existing -> existing.graphId().equals(graph.graphId()));
            history.addLast(graph);
            while (history.size() > capacityPerUser) {
                history.removeFirst();
            }
        }
    }

    @Override
    public Optional<EvidenceGraph> find(String graphId, String userId) {
        Deque<EvidenceGraph> history = graphs.get(userId);
        if (history == null || graphId == null) {
            return Optional.empty();
        }
        synchronized (history) {
            return history.stream()
                    .filter(graph -> graph.graphId().equals(graphId))
                    .findFirst();
        }
    }

    @Override
    public List<EvidenceGraph> listByRun(String runId, String userId) {
        Deque<EvidenceGraph> history = graphs.get(userId);
        if (history == null || runId == null) {
            return List.of();
        }
        synchronized (history) {
            return new ArrayList<>(
                    history.stream().filter(graph -> graph.runId().equals(runId)).toList());
        }
    }
}
