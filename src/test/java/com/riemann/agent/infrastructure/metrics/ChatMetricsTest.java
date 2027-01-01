package com.riemann.agent.infrastructure.metrics;

import static org.assertj.core.api.Assertions.assertThat;

import com.riemann.agent.application.quota.QuotaExceededException;
import com.riemann.agent.domain.AgentEvent;
import io.micrometer.core.instrument.MockClock;
import io.micrometer.core.instrument.simple.SimpleConfig;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import reactor.core.publisher.Flux;
import reactor.test.StepVerifier;

class ChatMetricsTest {
    private final MockClock clock = new MockClock();
    private final SimpleMeterRegistry registry =
            new SimpleMeterRegistry(SimpleConfig.DEFAULT, clock);
    private final ChatMetrics metrics = new ChatMetrics(registry);
    private final AgentEvent token = new AgentEvent.Token("answer");
    private final AgentEvent end = new AgentEvent.Completed("c");

    @Test
    void oneFirstAnswerPerSubscription() {
        var events =
                metrics.observe(
                        Flux.just(new AgentEvent.Token(" "), token, token, end)
                                .doOnNext(event -> clock.add(Duration.ofMillis(20))));
        events.blockLast();
        events.blockLast();
        var timer = registry.get("agent.chat.first.token").timer();
        assertThat(timer.count()).isEqualTo(2);
        assertThat(timer.mean(TimeUnit.MILLISECONDS)).isEqualTo(40);
        assertThat(count("completed")).isEqualTo(2);
    }

    @Test
    void distinguishUnsuccessfulAttempts() {
        metrics.observe(Flux.just(end)).blockLast();
        metrics.observe(Flux.just(token)).blockLast();
        metrics.observe(Flux.just(new AgentEvent.Usage(10, 9, true), end)).blockLast();
        StepVerifier.create(metrics.observe(Flux.never())).thenCancel().verify();
        StepVerifier.create(metrics.observe(Flux.error(new IllegalArgumentException())))
                .verifyError(IllegalArgumentException.class);
        StepVerifier.create(
                        metrics.observe(
                                Flux.error(
                                        new QuotaExceededException(
                                                QuotaExceededException.Kind.CONCURRENCY, "busy"))))
                .verifyError(QuotaExceededException.class);
        assertThat(count("limited")).isEqualTo(2);
        for (String outcome : new String[] {"incomplete", "error", "cancelled", "empty"}) {
            assertThat(count(outcome)).isEqualTo(1);
        }
    }

    private double count(String outcome) {
        return registry.get("agent.chat.attempts").tag("outcome", outcome).counter().count();
    }
}
