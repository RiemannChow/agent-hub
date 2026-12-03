package com.riemann.agent.infrastructure.cache;

import java.util.List;
import java.util.Optional;

/** User-scoped SPI for cached answers. */
public interface SemanticCacheStore {

    void put(CachedAnswer answer);

    List<CachedAnswer> list(String userId);

    Optional<CachedAnswer> find(String id, String userId);

    void remove(String id, String userId);
}
