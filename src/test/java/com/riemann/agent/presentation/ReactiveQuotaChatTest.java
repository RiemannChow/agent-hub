package com.riemann.agent.presentation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.riemann.agent.application.ConversationAppService;
import com.riemann.agent.application.MemoryExtractor;
import com.riemann.agent.application.quota.AgentQuotaProperties;
import com.riemann.agent.application.quota.AgentQuotaService;
import com.riemann.agent.auth.AuthenticatedUser;
import com.riemann.agent.domain.AgentEvent;
import com.riemann.agent.domain.AgentOrchestrationService;
import com.riemann.agent.domain.Conversation;
import com.riemann.agent.infrastructure.inmemory.InMemoryConversationRepository;
import com.riemann.agent.infrastructure.state.RedisQuotaState;
import com.riemann.agent.infrastructure.state.StateBackendProperties;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.ReactiveRedisConnectionFactory;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.Sinks;
import reactor.core.scheduler.Schedulers;
import reactor.test.StepVerifier;

class ReactiveQuotaChatTest {
    private final Sinks.One<Long> reply = Sinks.one();
    private final Sinks.One<String> released = Sinks.one();
    private final AtomicInteger releases = new AtomicInteger();
    private final StateBackendProperties props = new StateBackendProperties();

    private final ReactiveStringRedisTemplate redis =
            new ReactiveStringRedisTemplate(mock(ReactiveRedisConnectionFactory.class)) {
                @Override
                public <T> Flux<T> execute(RedisScript<T> script, List<String> keys, List<?> args) {
                    return Flux.defer(
                            () -> {
                                if (keys.size() == 3)
                                    return reply.asMono().map(script.getResultType()::cast).flux();
                                releases.incrementAndGet();
                                released.tryEmitValue(keys.get(1));
                                return Flux.just(script.getResultType().cast(0L));
                            });
                }
            };
    private final AgentQuotaService quota =
            new AgentQuotaService(
                    new AgentQuotaProperties(), new RedisQuotaState(redis, null, props));

    @Test
    void delayedAcquireOnReactiveChatPost() {
        AgentOrchestrationService agent =
                new AgentOrchestrationService() {
                    public Flux<AgentEvent> converse(Conversation c, String text) {
                        return Flux.just(
                                new AgentEvent.Token("ok"),
                                new AgentEvent.Completed(c.id().value()));
                    }

                    public boolean cancel(String id) {
                        return false;
                    }
                };
        MemoryExtractor extractor =
                new MemoryExtractor(null, null) {
                    @Override
                    public Mono<List<String>> extract(String prompt, String answer, String user) {
                        return Mono.just(List.of());
                    }
                };
        var app =
                new ConversationAppService(
                        new InMemoryConversationRepository(), agent, extractor, null, quota);
        var ctrl =
                new AgentChatController(
                        app, new ConversationEventBus(new ConversationEventBusProperties()));
        var exchange =
                MockServerWebExchange.from(MockServerHttpRequest.post("/api/agent/chat").build());
        AuthenticatedUser.bind(exchange, "abc");
        var request = new AgentChatController.ChatRequest(null, "test chat", "example", null);
        StepVerifier.create(
                        Flux.defer(() -> ctrl.chat(request, exchange))
                                .subscribeOn(Schedulers.parallel()))
                .thenAwait(Duration.ofMillis(30))
                .then(() -> reply.tryEmitValue(0L))
                .assertNext(frame -> assertThat(frame.event()).isEqualTo("token"))
                .assertNext(frame -> assertThat(frame.event()).isEqualTo("completed"))
                .expectComplete()
                .verify(Duration.ofSeconds(5));
        assertThat(releases.get()).isOne();
    }

    @Test
    void cancelWhileAcquiringWaitsForTheReplyAndReleasesExactlyOnce() {
        var request = quota.withQuota("user", () -> Flux.never()).subscribe();
        request.dispose();
        assertThat(releases.get()).isZero();
        reply.tryEmitValue(0L);
        assertThat(released.asMono().block(Duration.ofSeconds(2))).contains("concurrent:");
        assertThat(releases.get()).isOne();
    }

    @Test
    void cancelledTurnReturnsTheSlot() {
        reply.tryEmitValue(0L);
        StepVerifier.create(
                        quota.withQuota(
                                "user", () -> Flux.just("started").concatWith(Flux.never())))
                .expectNext("started")
                .thenCancel()
                .verify();
        assertThat(releases.get()).isOne();
    }

    @Test
    void errorsReleaseTheSlot() {
        reply.tryEmitValue(0L);
        StepVerifier.create(
                        quota.withQuota(
                                "user", () -> Flux.error(new IllegalStateException("failed"))))
                .expectErrorMessage("failed")
                .verify();
        assertThat(releases.get()).isOne();
    }

    @Test
    void timeoutCleansUpTheSpecificLease() {
        props.setCommandTimeout(Duration.ofMillis(50));
        StepVerifier.create(quota.withQuota("user", () -> Flux.just("never")))
                .expectError(TimeoutException.class)
                .verify(Duration.ofSeconds(3));
        assertThat(releases.get()).isOne();
    }

    @Test
    void refusalNeverReleasesAnotherTurnsSlot() {
        reply.tryEmitValue(2L);
        StepVerifier.create(quota.withQuota("user", () -> Flux.just("never")))
                .expectError(com.riemann.agent.application.quota.QuotaExceededException.class)
                .verify();
        assertThat(releases.get()).isZero();
    }
}
