package com.riemann.agent.infrastructure.runlog;

import java.time.Instant;
import java.util.Map;

/**
 * Immutable version descriptor for one agent run.
 *
 * <p>A snapshot pins every input that can change the answer: the model, the configuration version,
 * the tool versions, the data snapshot hash and the sampling seed. Together with the event log it
 * makes a run reproducible, forkable and bisectable, the same way a commit is in source control.
 */
public record RunSnapshot(
        String runId,
        String userId,
        String branch,
        String baseRunId,
        int checkoutStep,
        String model,
        String configVersion,
        String dataSnapshotHash,
        String seed,
        Map<String, String> toolVersions,
        Instant createdAt) {

    public static final String DEFAULT_BRANCH = "main";

    public RunSnapshot {
        if (runId == null || runId.isBlank()) {
            throw new IllegalArgumentException("runId must not be blank");
        }
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("userId must not be blank");
        }
        branch = branch == null || branch.isBlank() ? DEFAULT_BRANCH : branch;
        baseRunId = baseRunId == null ? "" : baseRunId;
        if (checkoutStep < 0) {
            throw new IllegalArgumentException("checkoutStep must not be negative");
        }
        model = model == null ? "" : model;
        configVersion = configVersion == null ? "" : configVersion;
        dataSnapshotHash = dataSnapshotHash == null ? "" : dataSnapshotHash;
        seed = seed == null || seed.isBlank() ? "0" : seed;
        toolVersions = toolVersions == null ? Map.of() : Map.copyOf(toolVersions);
        createdAt = createdAt == null ? Instant.now() : createdAt;
    }
}
