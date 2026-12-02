package com.riemann.agent.infrastructure.runlog;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Bounded in-memory snapshot store; a DB implementation can replace it behind the same SPI. */
public class InMemoryRunSnapshotStore implements RunSnapshotStore {

    private final int capacityPerUser;
    private final Map<String, Deque<RunSnapshot>> snapshots = new ConcurrentHashMap<>();

    public InMemoryRunSnapshotStore(int capacityPerUser) {
        if (capacityPerUser <= 0) {
            throw new IllegalArgumentException("capacityPerUser must be greater than 0");
        }
        this.capacityPerUser = capacityPerUser;
    }

    @Override
    public void save(RunSnapshot snapshot) {
        Deque<RunSnapshot> history =
                snapshots.computeIfAbsent(snapshot.userId(), key -> new ArrayDeque<>());
        synchronized (history) {
            history.removeIf(existing -> existing.runId().equals(snapshot.runId()));
            history.addLast(snapshot);
            while (history.size() > capacityPerUser) {
                history.removeFirst();
            }
        }
    }

    @Override
    public Optional<RunSnapshot> find(String runId, String userId) {
        Deque<RunSnapshot> history = snapshots.get(userId);
        if (history == null || runId == null) {
            return Optional.empty();
        }
        synchronized (history) {
            return history.stream()
                    .filter(snapshot -> snapshot.runId().equals(runId))
                    .findFirst();
        }
    }

    @Override
    public List<RunSnapshot> list(String userId) {
        Deque<RunSnapshot> history = snapshots.get(userId);
        if (history == null) {
            return List.of();
        }
        synchronized (history) {
            return new ArrayList<>(history);
        }
    }
}
