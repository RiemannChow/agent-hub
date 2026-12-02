package com.riemann.agent.infrastructure.runlog;

import com.riemann.agent.infrastructure.eventlog.EventLogStore;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the run-versioning foundation without changing existing orchestration behaviour. */
@Configuration
public class RunGitConfig {

    @Bean
    public RunSnapshotStore runSnapshotStore() {
        return new InMemoryRunSnapshotStore(128);
    }

    @Bean
    public RunReplayService runReplayService(
            EventLogStore eventLogStore, RunSnapshotStore snapshotStore) {
        return new RunReplayService(eventLogStore, snapshotStore);
    }
}
