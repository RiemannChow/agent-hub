package com.riemann.agent.infrastructure.collaboration;

import java.util.Optional;

/** User-scoped SPI for submitted DAGs and their runs. */
public interface DagStore {

    void saveDag(TaskDag dag);

    Optional<TaskDag> findDag(String id, String userId);

    void save(DagRun run);

    Optional<DagRun> find(String runId, String userId);
}
