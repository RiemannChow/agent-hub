package com.riemann.agent.infrastructure.collaboration;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Thread-safe in-memory {@link DagStore}; every key is scoped by user id. */
public class InMemoryDagStore implements DagStore {

    private final Map<String, TaskDag> dags = new ConcurrentHashMap<>();
    private final Map<String, DagRun> runs = new ConcurrentHashMap<>();

    @Override
    public void saveDag(TaskDag dag) {
        dags.put(key(dag.id(), dag.userId()), dag);
    }

    @Override
    public Optional<TaskDag> findDag(String id, String userId) {
        if (id == null || userId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(dags.get(key(id, userId)));
    }

    @Override
    public void save(DagRun run) {
        runs.put(key(run.runId(), run.userId()), run);
    }

    @Override
    public Optional<DagRun> find(String runId, String userId) {
        if (runId == null || userId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(runs.get(key(runId, userId)));
    }

    private static String key(String id, String userId) {
        return userId + "\u0000" + id;
    }
}
