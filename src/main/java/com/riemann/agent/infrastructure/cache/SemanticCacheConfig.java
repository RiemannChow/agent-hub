package com.riemann.agent.infrastructure.cache;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the semantic cache with a bounded in-memory store. */
@Configuration
public class SemanticCacheConfig {

    @Value("${agent.cache.capacity-per-user:500}")
    private int capacityPerUser;

    @Bean
    public SemanticCacheStore semanticCacheStore() {
        return new InMemorySemanticCacheStore(capacityPerUser);
    }

    @Bean
    public SemanticCacheService semanticCacheService(SemanticCacheStore store) {
        return new SemanticCacheService(store);
    }
}
