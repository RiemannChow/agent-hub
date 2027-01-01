package com.riemann.agent.application;

import static org.mockito.Mockito.*;

import com.riemann.agent.application.quota.AgentQuotaService;
import com.riemann.agent.domain.*;
import java.util.List;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.*;
import reactor.test.StepVerifier;

class ConversationCommitTest {
    private final ConversationId id = new ConversationId("turn");
    private final AgentEvent.Token token = new AgentEvent.Token("answer");
    private final AgentEvent.Completed done = new AgentEvent.Completed("turn");
    private final ConversationRepository repo =
            mock(ConversationRepository.class, CALLS_REAL_METHODS);
    private final MemoryExtractor extractor = mock(MemoryExtractor.class);
    private final AgentOrchestrationService agent = mock(AgentOrchestrationService.class);
    private final Sinks.Empty<Void> append = Sinks.empty();
    private final Sinks.Empty<Void> state = Sinks.empty();

    private Flux<AgentEvent> chat() {
        doReturn(Mono.empty()).when(repo).findById(id);
        when(repo.save(any())).thenReturn(Mono.empty());
        when(repo.appendMessages(eq(id), anyList()))
                .thenReturn(Mono.empty())
                .thenReturn(append.asMono());
        when(repo.updateAgentState(eq(id), any())).thenReturn(state.asMono());
        when(agent.converse(any(), anyString(), anyMap())).thenReturn(Flux.just(token, done));
        when(extractor.extract(anyString(), anyString(), anyString()))
                .thenReturn(Mono.just(List.of()));
        return new ConversationAppService(
                        repo,
                        agent,
                        extractor,
                        null,
                        new AgentQuotaService(
                                new com.riemann.agent.application.quota.AgentQuotaProperties()))
                .chat("alice", "question", id);
    }

    @Test
    void completionWaitsForBothWrites() {
        StepVerifier.create(chat())
                .expectNext(token)
                .then(() -> verify(repo, never()).updateAgentState(any(), any()))
                .then(append::tryEmitEmpty)
                .then(() -> verifyNoInteractions(extractor))
                .then(state::tryEmitEmpty)
                .expectNext(done)
                .verifyComplete();
        verify(extractor).extract("question", "answer", "alice");
    }

    @Test
    void failedAppendPreventsStateAndCompletion() {
        StepVerifier.create(chat())
                .expectNext(token)
                .then(() -> append.tryEmitError(new IllegalStateException("append failed")))
                .verifyErrorMessage("append failed");
        verify(repo, never()).updateAgentState(any(), any());
        verifyNoInteractions(extractor);
    }

    @Test
    void failedStatePreventsCompletion() {
        StepVerifier.create(chat())
                .expectNext(token)
                .then(append::tryEmitEmpty)
                .then(() -> state.tryEmitError(new IllegalStateException("state failed")))
                .verifyErrorMessage("state failed");
        verifyNoInteractions(extractor);
    }

    @Test
    void retriesCannotStartAnotherTurnOrCrossUserScopes() {
        chat();
        append.tryEmitEmpty();
        state.tryEmitEmpty();
        var service =
                new ConversationAppService(
                        repo,
                        agent,
                        extractor,
                        null,
                        new AgentQuotaService(
                                new com.riemann.agent.application.quota.AgentQuotaProperties()));
        var attributes = java.util.Map.<String, Object>of("clientMessageId", "send-1");
        var first = service.chat("alice", "question", id, attributes);
        StepVerifier.create(first).expectNext(token, done).verifyComplete();
        StepVerifier.create(first).verifyErrorMessage("Turn already submitted");
        StepVerifier.create(service.reserveTurn("bob", "send-1", id)).verifyComplete();
        verify(agent, org.mockito.Mockito.times(1)).converse(any(), anyString(), anyMap());
    }
}
