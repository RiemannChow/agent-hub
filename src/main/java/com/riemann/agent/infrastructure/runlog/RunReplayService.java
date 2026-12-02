package com.riemann.agent.infrastructure.runlog;

import com.riemann.agent.infrastructure.eventlog.EventEnvelope;
import com.riemann.agent.infrastructure.eventlog.EventLogStore;
import java.util.List;
import java.util.UUID;

/**
 * Turns a run into a versioned, replayable object.
 *
 * <p>The event log supplies the ordered trajectory and the snapshot supplies the inputs that the
 * trajectory alone cannot explain. A branch is a new snapshot that points at a step of an existing
 * run; replay then returns the original prefix plus whatever the new branch produced.
 */
public class RunReplayService {

    private final EventLogStore eventLogStore;
    private final RunSnapshotStore snapshotStore;

    public RunReplayService(EventLogStore eventLogStore, RunSnapshotStore snapshotStore) {
        this.eventLogStore = eventLogStore;
        this.snapshotStore = snapshotStore;
    }

    /** Result of locating the first step that carries a failure marker. */
    public record BisectResult(
            String runId, int firstBadStep, int lastGoodStep, int totalSteps, boolean found) {}

    public RunSnapshot capture(RunSnapshot snapshot) {
        snapshotStore.save(snapshot);
        return snapshot;
    }

    /**
     * Forks a new branch from a step of an existing run. The branch inherits the original inputs
     * (model, config, tool versions, data hash and seed) so a later replay can change one variable
     * at a time.
     */
    public RunSnapshot branch(String runId, String userId, int checkoutStep, String branchName) {
        RunSnapshot base = require(runId, userId);
        if (checkoutStep < 0) {
            throw new IllegalArgumentException("checkoutStep must not be negative");
        }
        if (checkoutStep > eventLogStore.query(scope(runId, userId)).size()) {
            throw new IllegalArgumentException("checkoutStep is beyond the recorded trajectory");
        }
        RunSnapshot fork =
                new RunSnapshot(
                        UUID.randomUUID().toString(),
                        userId,
                        branchName == null || branchName.isBlank()
                                ? RunSnapshot.DEFAULT_BRANCH + "-fork"
                                : branchName,
                        base.runId(),
                        checkoutStep,
                        base.model(),
                        base.configVersion(),
                        base.dataSnapshotHash(),
                        base.seed(),
                        base.toolVersions(),
                        null);
        snapshotStore.save(fork);
        return fork;
    }

    /** Replays the recorded trajectory, starting at {@code fromStep} (1-based inclusive). */
    public List<EventEnvelope> replay(String runId, String userId, int fromStep) {
        require(runId, userId);
        return List.copyOf(eventLogStore.query(scope(runId, userId), Math.max(1, fromStep)));
    }

    /** Appends one marker event to a run, used to build a bisectable trajectory. */
    public EventEnvelope record(
            String runId,
            String userId,
            String type,
            String payload,
            String traceId,
            String configVersion) {
        return eventLogStore.append(
                EventEnvelope.of(
                        scope(runId, userId), type, traceId, configVersion, payload));
    }

    /**
     * Finds the first step whose event type and payload contain the given marker.
     *
     * <p>The predicate is monotonic over the recorded sequence ("step N is already bad"), so a
     * binary search over the monotonic boundary identifies the first bad step and its last good
     * predecessor without replaying every suffix.
     */
    public BisectResult bisect(
            String runId, String userId, String eventType, String payloadContains) {
        require(runId, userId);
        List<EventEnvelope> events = eventLogStore.query(scope(runId, userId));
        if (eventType == null || eventType.isBlank()) {
            throw new IllegalArgumentException("eventType must not be blank");
        }
        String needle = payloadContains == null ? "" : payloadContains;
        int low = 0;
        int high = events.size();
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (hasMarkerUpTo(events, mid, eventType, needle)) {
                high = mid;
            } else {
                low = mid + 1;
            }
        }
        boolean found = low < events.size() && hasMarkerUpTo(events, low, eventType, needle);
        int firstBad = found ? (int) events.get(low).sequence() : -1;
        int lastGood = found ? Math.max(0, firstBad - 1) : events.size();
        return new BisectResult(runId, firstBad, lastGood, events.size(), found);
    }

    public List<RunSnapshot> list(String userId) {
        return List.copyOf(snapshotStore.list(userId));
    }

    /** Returns the snapshot for a run, or fails when the run is unknown to this user. */
    public RunSnapshot view(String runId, String userId) {
        return require(runId, userId);
    }

    private RunSnapshot require(String runId, String userId) {
        return snapshotStore
                .find(runId, userId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown runId: " + runId));
    }

    private static boolean hasMarkerUpTo(
            List<EventEnvelope> events, int index, String type, String payloadContains) {
        for (int i = 0; i <= index && i < events.size(); i++) {
            EventEnvelope event = events.get(i);
            if (type.equals(event.type())
                    && (payloadContains.isEmpty() || event.payload().contains(payloadContains))) {
                return true;
            }
        }
        return false;
    }

    /** Event log keys are scoped so a guessed runId can never expose another user's trajectory. */
    private static String scope(String runId, String userId) {
        return userId + ":" + runId;
    }
}
