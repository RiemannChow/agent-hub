package com.riemann.agent.infrastructure.metrics;

import com.riemann.agent.application.quota.QuotaExceededException;
import com.riemann.agent.domain.AgentEvent;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.SignalType;

/**
 * Measure non-probe chat attempts after admission to the controller, including history persistence.
 */
@Component
public class ChatMetrics {
    private final MeterRegistry registry;
    private final Timer firstToken;

    public ChatMetrics(MeterRegistry registry) {
        this.registry = registry;
        firstToken =
                Timer.builder("agent.chat.first.token")
                        .description(
                                "Time from chat subscription to the first nonblank answer token")
                        .publishPercentileHistogram()
                        .register(registry);
    }

    public Flux<AgentEvent> observe(Flux<AgentEvent> events) {
        return Flux.defer(
                () -> {
                    Attempt attempt = new Attempt();
                    return events.doOnNext(attempt::accept)
                            .doOnError(
                                    error ->
                                            attempt.rejected =
                                                    error instanceof QuotaExceededException)
                            .doFinally(attempt::finish);
                });
    }

    private final class Attempt {
        private final Timer.Sample start = Timer.start(registry);
        private boolean answered;
        private boolean completed;
        private boolean rejected;
        private boolean limited;

        void accept(AgentEvent event) {
            if (!answered
                    && event instanceof AgentEvent.Token token
                    && token.delta() != null
                    && !token.delta().isBlank()) {
                answered = true;
                start.stop(firstToken);
            }
            if (event instanceof AgentEvent.Completed) completed = true;
            if (event instanceof AgentEvent.Usage usage && usage.exceeded()) limited = true;
        }

        void finish(SignalType signal) {
            String outcome;
            if (signal == SignalType.CANCEL) outcome = "cancelled";
            else if (rejected || limited) outcome = "limited";
            else if (signal == SignalType.ON_ERROR) outcome = "error";
            else if (!completed) outcome = "incomplete";
            else if (!answered) outcome = "empty";
            else outcome = "completed";
            registry.counter("agent.chat.attempts", "outcome", outcome).increment();
        }
    }
}
