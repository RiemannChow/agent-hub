package com.riemann.agent.infrastructure.state;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Redis counters shared by every replica: budget checks and slot acquisition are atomic. */
@Component
@ConditionalOnProperty(name = "agent.state.backend", havingValue = "redis")
public class RedisQuotaState extends RedisSupport implements QuotaState {

    private static final RedisScript<Long> ACQUIRE =
            new DefaultRedisScript<>(
                    """
                    local daily = tonumber(ARGV[1])
                    local maxConcurrent = tonumber(ARGV[2])
                    local ttl = tonumber(ARGV[3])
                    local used = tonumber(redis.call('GET', KEYS[2]) or '0')
                    if daily > 0 and used >= daily then return 1 end
                    local current = tonumber(redis.call('GET', KEYS[1]) or '0') + 1
                    if maxConcurrent > 0 and current > maxConcurrent then return 2 end
                    if KEYS[3] then redis.call('SET', KEYS[3], '1', 'EX', ttl) end
                    redis.call('SET', KEYS[1], current, 'EX', ttl)
                    return 0
                    """,
                    Long.class);

    private static final RedisScript<Long> RELEASE =
            new DefaultRedisScript<>(
                    """
                    if KEYS[2] and redis.call('DEL', KEYS[2]) == 0 then return 0 end
                    local current = tonumber(redis.call('GET', KEYS[1]) or '0')
                    if current <= 1 then redis.call('DEL', KEYS[1])
                    else redis.call('DECR', KEYS[1]) end
                    return 0
                    """,
                    Long.class);

    private static final long CONCURRENCY_TTL_SECONDS = 3600;

    public RedisQuotaState(
            ReactiveStringRedisTemplate redis, RedisJsonCodec codec, StateBackendProperties props) {
        super(redis, codec, props);
    }

    @Override
    public int acquire(String userId, long dailyTokenLimit, int maxConcurrentTurns) {
        String user = safe(userId);
        return await(
                acquireCommand(
                        List.of(concurrencyKey(user), tokensKey(user)),
                        dailyTokenLimit,
                        maxConcurrentTurns));
    }

    private Mono<Integer> acquireCommand(List<String> keys, long daily, int max) {
        return redis.execute(
                        ACQUIRE,
                        keys,
                        List.of(
                                String.valueOf(daily),
                                String.valueOf(max),
                                String.valueOf(CONCURRENCY_TTL_SECONDS)))
                .next()
                .map(Long::intValue)
                .switchIfEmpty(
                        Mono.error(new IllegalStateException("Missing Redis quota response")))
                .timeout(props.getCommandTimeout());
    }

    @Override
    public <T> Flux<T> withSlot(
            String userId, long daily, int max, Function<Integer, Flux<T>> work) {
        return Flux.defer(
                () -> {
                    String user = safe(userId);
                    String counter = concurrencyKey(user);
                    String lease = counter + ":" + UUID.randomUUID();
                    // A cancelled subscriber must still observe a pending acquire before returning
                    // its slot.
                    Mono<Integer> acquired =
                            acquireCommand(List.of(counter, tokensKey(user), lease), daily, max)
                                    .cache();
                    return Flux.usingWhen(
                            Mono.just(acquired),
                            result -> result.flatMapMany(work),
                            result ->
                                    result.onErrorReturn(0)
                                            .filter(code -> code == 0)
                                            // The lease check makes cleanup safe even if an acquire
                                            // timed out after execution.
                                            .flatMap(
                                                    ignored ->
                                                            redis.execute(
                                                                            RELEASE,
                                                                            List.of(counter, lease),
                                                                            List.of())
                                                                    .next()
                                                                    .timeout(
                                                                            props
                                                                                    .getCommandTimeout()))
                                            .then());
                });
    }

    @Override
    public void release(String userId) {
        await(redis.execute(RELEASE, List.of(concurrencyKey(safe(userId)))).next());
    }

    @Override
    public long recordTokens(String userId, long tokens, long dailyTokenLimit) {
        if (tokens <= 0) {
            return tokensUsedToday(userId);
        }
        return await(recordTokensAsync(userId, tokens, dailyTokenLimit));
    }

    @Override
    public Mono<Long> recordTokensAsync(String userId, long tokens, long dailyTokenLimit) {
        String key = tokensKey(safe(userId));
        if (tokens <= 0)
            return redis.opsForValue()
                    .get(key)
                    .map(Long::parseLong)
                    .defaultIfEmpty(0L)
                    .timeout(props.getCommandTimeout());
        return redis.opsForValue()
                .increment(key, tokens)
                .flatMap(total -> redis.expire(key, untilEndOfDay()).thenReturn(total))
                .timeout(props.getCommandTimeout());
    }

    @Override
    public long tokensUsedToday(String userId) {
        return Optional.ofNullable(awaitOrNull(redis.opsForValue().get(tokensKey(safe(userId)))))
                .map(Long::parseLong)
                .orElse(0L);
    }

    @Override
    public int concurrentTurns(String userId) {
        return Optional.ofNullable(
                        awaitOrNull(redis.opsForValue().get(concurrencyKey(safe(userId)))))
                .map(Integer::parseInt)
                .orElse(0);
    }

    private String concurrencyKey(String user) {
        return key("state", "quota", user, "concurrent");
    }

    private String tokensKey(String user) {
        return key("state", "quota", user, "tokens", LocalDate.now().toString());
    }

    private static String safe(String userId) {
        return (userId == null || userId.isBlank()) ? "anonymous" : userId;
    }
}
