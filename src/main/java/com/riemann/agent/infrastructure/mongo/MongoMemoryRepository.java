package com.riemann.agent.infrastructure.mongo;

import com.riemann.agent.domain.Memory;
import com.riemann.agent.domain.MemoryRepository;
import com.riemann.agent.domain.ScoredMemory;
import com.riemann.agent.infrastructure.seekdb.LocalEmbedder;
import java.time.Instant;
import java.util.Arrays;
import java.util.Comparator;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.ReactiveMongoTemplate;
import org.springframework.data.mongodb.core.mapping.Document;
import org.springframework.data.mongodb.core.mapping.MongoId;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** Local scoring over the user's retained memories requires no vector plugin. */
@Repository
@Profile("mongo")
public class MongoMemoryRepository implements MemoryRepository {
    @Document("agent_memory")
    private record Row(
            @MongoId String id,
            String userId,
            String content,
            Instant createdAt,
            double[] embedding) {
        Memory memory() {
            return new Memory(id, userId, content, createdAt);
        }

        ScoredMemory score(double[] vector) {
            double sum = 0;
            for (int i = 0; i < vector.length; i++) {
                double d = embedding[i] - vector[i];
                sum += d * d;
            }
            return new ScoredMemory(memory(), Math.sqrt(sum));
        }
    }

    private final ReactiveMongoTemplate mongo;

    public MongoMemoryRepository(ReactiveMongoTemplate mongo) {
        this.mongo = mongo;
    }

    private static Query forUser(String userId) {
        return Query.query(Criteria.where("userId").is(userId))
                .with(Sort.by(Sort.Direction.DESC, "createdAt", "_id"));
    }

    @Override
    public Mono<Void> save(Memory memory) {
        return mongo.insert(
                        new Row(
                                memory.id(),
                                memory.userId(),
                                memory.content(),
                                memory.createdAt(),
                                LocalEmbedder.embed(memory.content())))
                .then();
    }

    @Override
    public Flux<Memory> recent(String userId, int limit) {
        if (limit <= 0) return Flux.empty();
        return mongo.find(forUser(userId).limit(limit), Row.class).map(Row::memory);
    }

    private static double[] parse(String vector) {
        return Arrays.stream(vector.substring(1, vector.length() - 1).split(","))
                .mapToDouble(Double::parseDouble)
                .toArray();
    }

    private Flux<ScoredMemory> ranked(String userId, String query) {
        double[] vector = parse(query);
        return mongo.find(forUser(userId), Row.class)
                .filter(row -> row.embedding() != null && row.embedding().length == vector.length)
                .map(row -> row.score(vector))
                .sort(Comparator.comparingDouble(ScoredMemory::distance));
    }

    @Override
    public Flux<Memory> semanticRecall(
            String userId, String queryEmbedding, int limit, double maxDistance) {
        return ranked(userId, queryEmbedding)
                .filter(m -> m.distance() <= maxDistance)
                .take(Math.max(0, limit))
                .map(ScoredMemory::memory);
    }

    @Override
    public Mono<ScoredMemory> nearest(String userId, String queryEmbedding) {
        return ranked(userId, queryEmbedding).next();
    }

    @Override
    public Mono<Void> updateContent(String id, String content, String embedding) {
        return mongo.updateFirst(
                        Query.query(Criteria.where("_id").is(id)),
                        new Update().set("content", content).set("embedding", parse(embedding)),
                        Row.class)
                .then();
    }

    @Override
    public Mono<Void> trimTo(String userId, int keep) {
        Query stale = forUser(userId).skip(Math.max(0, keep));
        stale.fields().include("_id");
        return mongo.find(stale, Row.class)
                .map(Row::id)
                .collectList()
                .filter(ids -> !ids.isEmpty())
                .flatMap(
                        ids ->
                                mongo.remove(
                                        Query.query(
                                                Criteria.where("userId")
                                                        .is(userId)
                                                        .and("_id")
                                                        .in(ids)),
                                        Row.class))
                .then();
    }

    @Override
    public Mono<Void> backfillNullEmbeddings() {
        return mongo.find(Query.query(Criteria.where("embedding").is(null)), Row.class)
                .concatMap(
                        row ->
                                mongo.updateFirst(
                                        Query.query(
                                                Criteria.where("_id")
                                                        .is(row.id())
                                                        .and("embedding")
                                                        .is(null)),
                                        new Update()
                                                .set(
                                                        "embedding",
                                                        LocalEmbedder.embed(row.content())),
                                        Row.class))
                .then();
    }
}
