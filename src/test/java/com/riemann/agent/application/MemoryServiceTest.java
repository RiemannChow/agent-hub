package com.riemann.agent.application;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.riemann.agent.domain.Memory;
import com.riemann.agent.domain.MemoryRepository;
import com.riemann.agent.domain.ScoredMemory;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

class MemoryServiceTest {
    private final MemoryRepository repo = mock(MemoryRepository.class);
    private final MemoryService service = new MemoryService(repo);
    private final Memory prior = new Memory("id", "alice", "prefers blue", Instant.EPOCH);

    @ParameterizedTest
    @ValueSource(strings = {"blue", "prefers blue", "prefers blue charts"})
    void mergingNeverInserts(String text) {
        when(repo.nearest(eq("alice"), anyString()))
                .thenReturn(Mono.just(new ScoredMemory(prior, 0.1)));
        when(repo.updateContent(eq("id"), anyString(), anyString())).thenReturn(Mono.empty());
        StepVerifier.create(service.save("alice", text)).verifyComplete();
        verify(repo)
                .updateContent(
                        eq("id"),
                        eq(text.length() < prior.content().length() ? prior.content() : text),
                        anyString());
        verify(repo, never()).save(any());
        verify(repo, never()).trimTo(anyString(), anyInt());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void newFactInsertsAndTrimsOnce(boolean existing) {
        when(repo.nearest(eq("alice"), anyString()))
                .thenReturn(existing ? Mono.just(new ScoredMemory(prior, 0.9)) : Mono.empty());
        when(repo.save(any())).thenReturn(Mono.empty());
        when(repo.trimTo(eq("alice"), anyInt())).thenReturn(Mono.empty());
        StepVerifier.create(service.save("alice", "uses a bicycle")).verifyComplete();
        verify(repo).save(any());
        verify(repo).trimTo("alice", 50);
        verify(repo, never()).updateContent(anyString(), anyString(), anyString());
    }

    @Test
    void mergeFailureIsNotRetriedAsAnInsert() {
        when(repo.nearest(eq("alice"), anyString()))
                .thenReturn(Mono.just(new ScoredMemory(prior, 0.1)));
        when(repo.updateContent(anyString(), anyString(), anyString()))
                .thenReturn(Mono.error(new IllegalStateException("write failed")));
        StepVerifier.create(service.save("alice", "blue")).verifyErrorMessage("write failed");
        verify(repo, never()).save(any());
    }
}
