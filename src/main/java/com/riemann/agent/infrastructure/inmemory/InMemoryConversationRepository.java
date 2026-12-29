package com.riemann.agent.infrastructure.inmemory;

import com.riemann.agent.domain.AgentState;
import com.riemann.agent.domain.Conversation;
import com.riemann.agent.domain.ConversationId;
import com.riemann.agent.domain.ConversationRepository;
import com.riemann.agent.domain.Message;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * OceanBase 知识图谱问答场景下的「内存版」会话仓储（@Profile("oceanbase")）。
 *
 * <p>oceanbase profile 不依赖 SeekDB / MongoDB，故用进程内 Map 承载会话， 满足 {@code ConversationAppService}
 * 的端口依赖即可，无需外接数据库。 仅用于本地验证；重启即清空。
 */
@Repository
@Profile("oceanbase")
public class InMemoryConversationRepository implements ConversationRepository {

    private final Map<String, Conversation> store = new ConcurrentHashMap<>();

    /** Store metadata only. The service separately appends the new messages. */
    @Override
    public Mono<Void> save(Conversation conversation) {
        return Mono.fromRunnable(
                () ->
                        store.compute(
                                conversation.id().value(),
                                (key, previous) -> {
                                    Conversation next =
                                            new Conversation(
                                                            conversation.id(),
                                                            conversation.userId(),
                                                            conversation.persona(),
                                                            conversation.agentState())
                                                    .withUpdatedAt(Instant.now());
                                    if (previous != null) {
                                        if (!previous.userId().equals(conversation.userId())) {
                                            throw new com.riemann.agent.domain
                                                    .AccessDeniedException(
                                                    "Conversation owner mismatch");
                                        }
                                        previous.messages().forEach(next::addMessage);
                                    }
                                    return next;
                                }));
    }

    private static Conversation copy(Conversation source) {
        Conversation copy =
                new Conversation(
                                source.id(), source.userId(), source.persona(), source.agentState())
                        .withUpdatedAt(source.lastUpdated());
        source.messages().forEach(copy::addMessage);
        return copy;
    }

    @Override
    public Mono<Void> appendMessages(ConversationId id, List<Message> messages) {
        return Mono.fromRunnable(
                () ->
                        store.computeIfPresent(
                                id.value(),
                                (key, previous) -> {
                                    Conversation next = copy(previous);
                                    messages.forEach(next::addMessage);
                                    return next.withUpdatedAt(Instant.now());
                                }));
    }

    @Override
    public Mono<Conversation> findById(ConversationId id) {
        return Mono.fromSupplier(() -> store.get(id.value()))
                .map(InMemoryConversationRepository::copy);
    }

    @Override
    public Flux<Conversation> findByUserId(String userId) {
        return Flux.defer(() -> Flux.fromIterable(store.values()))
                .filter(c -> userId.equals(c.userId()))
                .sort(Comparator.comparing(Conversation::lastUpdated).reversed())
                .map(InMemoryConversationRepository::copy);
    }

    @Override
    public Mono<Void> updateAgentState(ConversationId id, AgentState state) {
        return Mono.fromRunnable(
                () ->
                        store.computeIfPresent(
                                id.value(),
                                (key, previous) ->
                                        copy(previous)
                                                .updateState(state)
                                                .withUpdatedAt(Instant.now())));
    }
}
