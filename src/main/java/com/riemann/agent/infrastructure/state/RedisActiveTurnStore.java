package com.riemann.agent.infrastructure.state;

import com.riemann.agent.infrastructure.execution.ActiveTurnRegistry.ActiveTurn;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Active turns visible to every replica, so stop/cancel can find the pod that owns a turn. */
@Component
@ConditionalOnProperty(name = "agent.state.backend", havingValue = "redis")
public class RedisActiveTurnStore extends RedisSupport implements ActiveTurnStore {

    private static final Duration TTL = Duration.ofHours(1);

    public RedisActiveTurnStore(
            ReactiveStringRedisTemplate redis, RedisJsonCodec codec, StateBackendProperties props) {
        super(redis, codec, props);
    }

    private record StoredTurn(
            String conversationId, String userId, String sessionId, long startedAt) {}

    private static final RedisScript<Long> REMOVE_IF_CURRENT =
            new DefaultRedisScript<>(
                    "if redis.call('GET', KEYS[1]) == ARGV[1] then return redis.call('DEL', KEYS[1]) else return 0 end",
                    Long.class);

    private String encode(ActiveTurn turn) {
        return codec.write(
                new StoredTurn(
                        turn.conversationId(),
                        turn.userId(),
                        turn.sessionId(),
                        turn.startedAt().toEpochMilli()));
    }

    private Mono<Boolean> put(ActiveTurn turn) {
        return redis.opsForValue()
                .set(turnKey(turn.conversationId()), encode(turn), TTL)
                .filter(Boolean.TRUE::equals)
                .switchIfEmpty(Mono.error(new IllegalStateException("Turn registration failed")))
                .timeout(props.getCommandTimeout());
    }

    private Mono<Long> remove(ActiveTurn turn) {
        return redis.execute(
                        REMOVE_IF_CURRENT,
                        List.of(turnKey(turn.conversationId())),
                        List.of(encode(turn)))
                .next()
                .timeout(props.getCommandTimeout());
    }

    @Override
    public <T> Flux<T> track(ActiveTurn turn, Flux<T> events) {
        return Flux.defer(
                () -> {
                    Mono<Boolean> registered = put(turn).cache();
                    return Flux.usingWhen(
                            Mono.just(registered),
                            ready -> ready.thenMany(events),
                            ready -> ready.onErrorReturn(false).then(remove(turn)));
                });
    }

    @Override
    public void register(ActiveTurn turn) {
        await(put(turn));
    }

    @Override
    public void unregister(ActiveTurn turn) {
        await(remove(turn));
    }

    @Override
    public Optional<ActiveTurn> find(String conversationId) {
        if (conversationId == null || conversationId.isBlank()) {
            return Optional.empty();
        }
        String json = awaitOrNull(redis.opsForValue().get(turnKey(conversationId)));
        if (json == null) {
            return Optional.empty();
        }
        StoredTurn stored = codec.read(json, StoredTurn.class);
        return Optional.of(
                new ActiveTurn(
                        stored.conversationId(),
                        stored.userId(),
                        stored.sessionId(),
                        Instant.ofEpochMilli(stored.startedAt())));
    }

    @Override
    public int activeCount() {
        ScanOptions options =
                ScanOptions.scanOptions().match(key("state", "turn", "*")).count(100).build();
        Long count = await(redis.scan(options).count());
        return count.intValue();
    }

    private String turnKey(String conversationId) {
        return key("state", "turn", conversationId);
    }
}
