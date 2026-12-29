package com.riemann.agent.infrastructure.state;

import com.riemann.agent.infrastructure.execution.ActiveTurnRegistry.ActiveTurn;
import java.util.Optional;
import reactor.core.publisher.Flux;

/** Storage strategy for the conversation-to-running-turn mapping. */
public interface ActiveTurnStore {

    default <T> Flux<T> track(ActiveTurn turn, Flux<T> events) {
        return Flux.using(
                () -> {
                    register(turn);
                    return turn;
                },
                ignored -> events,
                this::unregister);
    }

    void register(ActiveTurn turn);

    void unregister(ActiveTurn turn);

    Optional<ActiveTurn> find(String conversationId);

    int activeCount();
}
