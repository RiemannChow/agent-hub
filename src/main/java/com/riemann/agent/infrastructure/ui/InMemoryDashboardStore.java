package com.riemann.agent.infrastructure.ui;

import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Bounded in-memory dashboard store. */
public class InMemoryDashboardStore implements DashboardStore {

    private final int capacityPerUser;
    private final Map<String, Deque<Dashboard>> dashboards = new ConcurrentHashMap<>();

    public InMemoryDashboardStore(int capacityPerUser) {
        if (capacityPerUser <= 0) {
            throw new IllegalArgumentException("capacityPerUser must be greater than 0");
        }
        this.capacityPerUser = capacityPerUser;
    }

    @Override
    public void save(Dashboard dashboard) {
        Deque<Dashboard> history =
                dashboards.computeIfAbsent(dashboard.userId(), key -> new LinkedList<>());
        synchronized (history) {
            history.removeIf(existing -> existing.id().equals(dashboard.id()));
            history.addLast(dashboard);
            while (history.size() > capacityPerUser) {
                history.removeFirst();
            }
        }
    }

    @Override
    public Optional<Dashboard> find(String id, String userId) {
        Deque<Dashboard> history = dashboards.get(userId);
        if (history == null || id == null) {
            return Optional.empty();
        }
        synchronized (history) {
            return history.stream().filter(d -> d.id().equals(id)).findFirst();
        }
    }

    @Override
    public List<Dashboard> list(String userId) {
        Deque<Dashboard> history = dashboards.get(userId);
        if (history == null) {
            return List.of();
        }
        synchronized (history) {
            return new ArrayList<>(history);
        }
    }
}
