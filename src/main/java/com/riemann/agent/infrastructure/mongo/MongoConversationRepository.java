package com.riemann.agent.infrastructure.mongo;

import com.riemann.agent.domain.AgentPersona;
import com.riemann.agent.domain.AgentState;
import com.riemann.agent.domain.Conversation;
import com.riemann.agent.domain.ConversationId;
import com.riemann.agent.domain.ConversationRepository;
import com.riemann.agent.domain.Message;
import java.time.Instant;
import java.util.List;
import org.bson.Document;
import org.springframework.context.annotation.Profile;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.ReactiveMongoTemplate;
import org.springframework.data.mongodb.core.mapping.MongoId;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.mongodb.core.query.Update;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Repository
@Profile("mongo")
public class MongoConversationRepository implements ConversationRepository {
    @org.springframework.data.mongodb.core.mapping.Document("conversation")
    private record Row(
            @MongoId String id,
            String userId,
            AgentPersona persona,
            AgentState agentState,
            Instant updatedAt,
            List<Message> messages) {
        Conversation restore() {
            Conversation result =
                    new Conversation(new ConversationId(id), userId, persona, agentState)
                            .withUpdatedAt(updatedAt);
            if (messages != null) messages.forEach(result::addMessage);
            return result;
        }
    }

    private final ReactiveMongoTemplate mongo;

    public MongoConversationRepository(ReactiveMongoTemplate mongo) {
        this.mongo = mongo;
    }

    private static Query byId(ConversationId id) {
        return Query.query(Criteria.where("_id").is(id.value()));
    }

    @Override
    public Mono<Void> save(Conversation conversation) {
        // Only appendMessages owns the message array, including on the first turn.
        Update update =
                new Update()
                        .setOnInsert("userId", conversation.userId())
                        .set("persona", conversation.persona())
                        .set("agentState", conversation.agentState())
                        .set("updatedAt", Instant.now());
        return mongo.upsert(byId(conversation.id()), update, Row.class).then();
    }

    @Override
    public Mono<Void> appendMessages(ConversationId id, List<Message> messages) {
        if (messages == null || messages.isEmpty()) return Mono.empty();
        // Include the concrete type discriminator for the sealed Message hierarchy.
        Object[] batch =
                messages.stream()
                        .map(
                                message -> {
                                    Document doc = new Document();
                                    mongo.getConverter().write(message, doc);
                                    return doc;
                                })
                        .toArray();
        Update update = new Update().set("updatedAt", Instant.now());
        update.push("messages").each(batch);
        return updateExisting(id, update);
    }

    private Mono<Void> updateExisting(ConversationId id, Update update) {
        return mongo.updateFirst(byId(id), update, Row.class)
                .flatMap(
                        result ->
                                result.getMatchedCount() == 1
                                        ? Mono.empty()
                                        : Mono.error(
                                                new IllegalStateException(
                                                        "Conversation does not exist")));
    }

    @Override
    public Mono<Conversation> findById(ConversationId id) {
        return mongo.findOne(byId(id), Row.class).map(Row::restore);
    }

    @Override
    public Flux<Conversation> findByUserId(String userId) {
        Query query =
                Query.query(Criteria.where("userId").is(userId))
                        .with(Sort.by(Sort.Direction.DESC, "updatedAt"));
        return mongo.find(query, Row.class).map(Row::restore);
    }

    @Override
    public Mono<Void> updateAgentState(ConversationId id, AgentState state) {
        return updateExisting(
                id, new Update().set("agentState", state).set("updatedAt", Instant.now()));
    }
}
