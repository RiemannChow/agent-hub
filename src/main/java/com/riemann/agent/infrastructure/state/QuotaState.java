package com.riemann.agent.infrastructure.state;

import java.util.function.Function;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Storage strategy behind {@code AgentQuotaService}. */
public interface QuotaState {

    /**
     * Atomically checks the daily token budget and takes one concurrency slot.
     *
     * @return 0 = allowed, 1 = daily budget exhausted, 2 = concurrency limit reached
     */
    int acquire(String userId, long dailyTokenLimit, int maxConcurrentTurns);

    void release(String userId);

    /** Adds tokens to today's counter and returns the new total. */
    long recordTokens(String userId, long tokens, long dailyTokenLimit);

    /** Keep slot ownership inside the subscription, including error and cancellation. */
    default <T> Flux<T> withSlot(
            String userId, long limit, int max, Function<Integer, Flux<T>> work) {
        return Flux.using(
                () -> acquire(userId, limit, max),
                work,
                result -> {
                    if (result == 0) release(userId);
                });
    }

    default Mono<Long> recordTokensAsync(String userId, long tokens, long limit) {
        return Mono.fromSupplier(() -> recordTokens(userId, tokens, limit));
    }

    long tokensUsedToday(String userId);

    int concurrentTurns(String userId);
}
