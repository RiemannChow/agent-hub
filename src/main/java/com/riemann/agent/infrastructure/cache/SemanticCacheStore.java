package com.riemann.agent.infrastructure.cache;

import com.riemann.agent.infrastructure.cache.SemanticCacheService.InvalidationResult;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/** User-scoped SPI for cached answers. */
public interface SemanticCacheStore {

    void put(CachedAnswer answer);

    List<CachedAnswer> list(String userId);

    Optional<CachedAnswer> find(String id, String userId);

    /** Count a hit atomically unless the selected answer has been removed or replaced. */
    Optional<CachedAnswer> recordHit(CachedAnswer selected);

    /** Evaluate the predicate and report removals and retained IDs in one per-user operation. */
    InvalidationResult invalidate(String userId, Predicate<CachedAnswer> affected);

    void remove(String id, String userId);
}
