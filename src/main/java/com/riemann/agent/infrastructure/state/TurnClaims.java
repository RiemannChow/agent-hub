package com.riemann.agent.infrastructure.state;

import java.time.Instant;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.ReactiveMongoTemplate;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/** An immutable claim points to the conversation that owns the persisted outcome. */
@Component
public class TurnClaims {
    @Document("chat_turn_claims")
    public record Claim(@Id String id, String conversation, Instant createdAt) {}

    private final ReactiveMongoTemplate mongo;

    public TurnClaims(ReactiveMongoTemplate mongo) {
        this.mongo = mongo;
    }

    /** Return the original conversation on conflict. Never execute on ambiguous storage errors. */
    public Mono<String> reserve(String key, String conversation) {
        return mongo.insert(new Claim(key, conversation, Instant.now()))
                .then(Mono.<String>empty())
                .onErrorResume(
                        DuplicateKeyException.class,
                        conflict ->
                                mongo.findById(key, Claim.class)
                                        .switchIfEmpty(Mono.error(conflict))
                                        .map(Claim::conversation));
    }
}
