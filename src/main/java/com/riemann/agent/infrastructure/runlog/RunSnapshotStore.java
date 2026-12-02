package com.riemann.agent.infrastructure.runlog;

import java.util.List;
import java.util.Optional;

/** Storage SPI for run snapshots. Keys are always scoped by the authenticated user. */
public interface RunSnapshotStore {

    void save(RunSnapshot snapshot);

    Optional<RunSnapshot> find(String runId, String userId);

    List<RunSnapshot> list(String userId);
}
