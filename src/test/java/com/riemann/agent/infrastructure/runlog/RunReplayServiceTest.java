package com.riemann.agent.infrastructure.runlog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.riemann.agent.infrastructure.eventlog.EventEnvelope;
import com.riemann.agent.infrastructure.eventlog.InMemoryEventLogStore;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RunReplayServiceTest {

    private RunReplayService service() {
        return new RunReplayService(
                new InMemoryEventLogStore(64), new InMemoryRunSnapshotStore(16));
    }

    private RunSnapshot snapshot(String runId, String userId) {
        return new RunSnapshot(
                runId,
                userId,
                "main",
                "",
                0,
                "hy4",
                "config-v1",
                "data-abc",
                "42",
                Map.of("seek_sql_query", "1.0.0"),
                null);
    }

    @Test
    void capturesAndReplaysFromARequestedStep() {
        RunReplayService service = service();
        service.capture(snapshot("run-1", "u1"));
        service.record("run-1", "u1", "START", "", "t", "config-v1");
        service.record("run-1", "u1", "TOOL_CALL", "seek_sql_query", "t", "config-v1");
        service.record("run-1", "u1", "TOOL_CALL", "bad", "t", "config-v1");

        List<EventEnvelope> all = service.replay("run-1", "u1", 1);
        assertEquals(3, all.size());
        assertEquals(2, service.replay("run-1", "u1", 2).size());
        assertEquals("seek_sql_query", all.get(1).payload());
    }

    @Test
    void branchInheritsInputsAndPointsAtCheckoutStep() {
        RunReplayService service = service();
        service.capture(snapshot("run-1", "u1"));
        service.record("run-1", "u1", "STEP", "1", "t", "config-v1");
        service.record("run-1", "u1", "STEP", "2", "t", "config-v1");

        RunSnapshot fork = service.branch("run-1", "u1", 1, "fix-sql");

        assertEquals("run-1", fork.baseRunId());
        assertEquals(1, fork.checkoutStep());
        assertEquals("fix-sql", fork.branch());
        assertEquals("hy4", fork.model());
        assertEquals("config-v1", fork.configVersion());
        assertEquals("data-abc", fork.dataSnapshotHash());
        assertEquals("42", fork.seed());
        assertEquals(Map.of("seek_sql_query", "1.0.0"), fork.toolVersions());
        assertEquals(2, service.list("u1").size());
        assertThrows(
                IllegalArgumentException.class,
                () -> service.branch("run-1", "u1", 99, "invalid"));
    }

    @Test
    void bisectLocatesFirstFailureMarker() {
        RunReplayService service = service();
        service.capture(snapshot("run-1", "u1"));
        service.record("run-1", "u1", "STEP", "ok", "t", "config-v1");
        service.record("run-1", "u1", "STEP", "ok", "t", "config-v1");
        service.record("run-1", "u1", "ERROR", "ungrounded", "t", "config-v1");
        service.record("run-1", "u1", "STEP", "ok", "t", "config-v1");

        RunReplayService.BisectResult result =
                service.bisect("run-1", "u1", "ERROR", "ungrounded");

        assertTrue(result.found());
        assertEquals(3, result.firstBadStep());
        assertEquals(2, result.lastGoodStep());
        assertEquals(4, result.totalSteps());
        assertFalse(service.bisect("run-1", "u1", "ERROR", "missing").found());
    }

    @Test
    void runsAreScopedToTheirOwner() {
        RunReplayService service = service();
        service.capture(snapshot("run-1", "u1"));
        service.record("run-1", "u1", "START", "secret", "t", "config-v1");

        assertThrows(IllegalArgumentException.class, () -> service.view("run-1", "u2"));
        assertTrue(service.replay("run-1", "u1", 1).stream()
                .anyMatch(event -> "secret".equals(event.payload())));
    }
}
