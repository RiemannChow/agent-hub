package com.riemann.agent.application;

import com.riemann.agent.application.quota.AgentQuotaService;
import com.riemann.agent.application.quota.QuotaExceededException;
import com.riemann.agent.domain.*;
import com.riemann.agent.domain.AgentEvent;
import com.riemann.agent.domain.AgentOrchestrationService;
import com.riemann.agent.domain.AgentState;
import com.riemann.agent.domain.Conversation;
import com.riemann.agent.domain.ConversationId;
import com.riemann.agent.domain.ConversationRepository;
import com.riemann.agent.domain.Message;
import com.riemann.agent.infrastructure.state.CommandBus;
import com.riemann.agent.infrastructure.state.IdempotencyGuard;
import com.riemann.agent.infrastructure.state.InMemoryIdempotencyGuard;
import com.riemann.agent.infrastructure.state.OutboxEvent;
import com.riemann.agent.infrastructure.state.OutboxStore;
import com.riemann.agent.infrastructure.state.TurnClaims;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** 应用层用例服务：编排“保存用户消息 → 调用编排 → 持久化状态”。 整条链路运行在响应式非阻塞链路上，禁止出现 .block()。 */
@Service
public class ConversationAppService {

    private static final Logger log = LoggerFactory.getLogger(ConversationAppService.class);
    private static final Duration EXTRACTION_TIMEOUT = Duration.ofSeconds(30);

    private final ConversationRepository repository;
    private final AgentOrchestrationService orchestration;
    private final MemoryExtractor memoryExtractor;
    private final MemoryService memoryService;
    private final AgentQuotaService quota;
    private final CommandBus commandBus;
    private final IdempotencyGuard idempotencyGuard;
    private final OutboxStore outboxStore;
    private TurnClaims turnClaims;

    @Autowired
    void useTurnClaims(TurnClaims claims) {
        turnClaims = claims;
    }

    /** Claim before registering a stream, creating a conversation or starting any tools. */
    public Mono<String> reserveTurn(String userId, String requestId, ConversationId conversation) {
        String key = userId.length() + ":" + userId + ":" + requestId;
        return Mono.defer(
                () -> {
                    if (turnClaims != null) return turnClaims.reserve(key, conversation.value());
                    return idempotencyGuard.tryAcquire(key)
                            ? Mono.empty()
                            : Mono.just(conversation.value());
                });
    }

    public ConversationAppService(
            ConversationRepository repository,
            AgentOrchestrationService orchestration,
            MemoryExtractor memoryExtractor,
            MemoryService memoryService,
            AgentQuotaService quota) {
        this(
                repository,
                orchestration,
                memoryExtractor,
                memoryService,
                quota,
                (CommandBus) null,
                null,
                null);
    }

    @Autowired
    public ConversationAppService(
            ConversationRepository repository,
            AgentOrchestrationService orchestration,
            MemoryExtractor memoryExtractor,
            MemoryService memoryService,
            AgentQuotaService quota,
            ObjectProvider<CommandBus> commandBus,
            ObjectProvider<IdempotencyGuard> idempotencyGuard,
            ObjectProvider<OutboxStore> outboxStore) {
        this(
                repository,
                orchestration,
                memoryExtractor,
                memoryService,
                quota,
                commandBus.getIfAvailable(),
                idempotencyGuard.getIfAvailable(),
                outboxStore.getIfAvailable());
    }

    private ConversationAppService(
            ConversationRepository repository,
            AgentOrchestrationService orchestration,
            MemoryExtractor memoryExtractor,
            MemoryService memoryService,
            AgentQuotaService quota,
            CommandBus commandBus,
            IdempotencyGuard idempotencyGuard,
            OutboxStore outboxStore) {
        this.repository = repository;
        this.orchestration = orchestration;
        this.memoryExtractor = memoryExtractor;
        this.memoryService = memoryService;
        this.quota = quota;
        this.commandBus = commandBus;
        this.idempotencyGuard =
                idempotencyGuard == null
                        ? new InMemoryIdempotencyGuard(Duration.ofMinutes(10))
                        : idempotencyGuard;
        this.outboxStore = outboxStore;
    }

    /**
     * 处理一次对话。若会话不存在则新建。
     *
     * <p>进入真正的编排之前先过配额：并发名额在 {@code defer} 里占用， 在事件流终止（正常结束 / 异常 / 客户端取消）时通过 {@code doFinally} 归还，
     * 保证三条终止路径都不会把许可漏掉。
     *
     * @throws QuotaExceededException 并发超限或当日 token 预算用尽（由控制器转成 SSE error 帧）
     */
    public Flux<AgentEvent> chat(String userId, String userInput, ConversationId conversationId) {
        return chat(userId, userInput, conversationId, Map.of());
    }

    /**
     * 带请求级属性的对话（A2A 委托等场景使用）。
     *
     * <p>属性会一路透传到 {@code RuntimeContext}，让工具能读到「这次请求是第几跳委托」。
     */
    public Flux<AgentEvent> chat(
            String userId,
            String userInput,
            ConversationId conversationId,
            Map<String, Object> attributes) {
        Map<String, Object> attrs = (attributes == null) ? Map.of() : attributes;
        Flux<AgentEvent> work =
                quota.withQuota(userId, () -> doChat(userId, userInput, conversationId, attrs));
        if (!(attrs.get("clientMessageId") instanceof String key) || key.isBlank()) return work;
        return reserveTurn(userId, key, conversationId)
                .flatMap(
                        original -> Mono.error(new IllegalStateException("Turn already submitted")))
                .thenMany(work);
    }

    private Flux<AgentEvent> doChat(
            String userId,
            String userInput,
            ConversationId conversationId,
            Map<String, Object> attributes) {
        // A conversation id is not a secret. Without this check a caller could pass another
        // user's conversationId and have messages appended to that conversation.
        Mono<Conversation> convMono =
                repository
                        .findByIdForUser(conversationId, userId)
                        .switchIfEmpty(
                                Mono.fromCallable(
                                        () -> createConversation(userId, conversationId)));

        return convMono.flatMapMany(
                conv -> {
                    // 1) 追加并落库本轮用户消息
                    Message.UserMessage userMsg =
                            new Message.UserMessage(conv.id().value(), userInput, Instant.now());
                    Conversation withUser = conv.addMessage(userMsg);
                    Mono<Void> persistUser =
                            repository
                                    .save(withUser)
                                    .then(
                                            repository.appendMessages(
                                                    withUser.id(), List.of(userMsg)));

                    // 2) 驱动编排（注入完整历史），并捕获本轮产生的工具/助手消息用于持久化
                    List<Message> captured = new ArrayList<>();
                    StringBuilder assistantText = new StringBuilder();
                    // 同一回合内消息时间戳严格递增，保证按 created_at 回放顺序稳定
                    long[] seq = {System.currentTimeMillis()};

                    Flux<AgentEvent> events =
                            orchestration
                                    .converse(withUser, userInput, attributes)
                                    .concatMap(
                                            ev -> {
                                                if (ev instanceof AgentEvent.ToolCalling tc) {
                                                    captured.add(
                                                            new Message.ToolCallMessage(
                                                                    conv.id().value(),
                                                                    tc.toolName(),
                                                                    tc.arguments(),
                                                                    Instant.ofEpochMilli(
                                                                            seq[0]++)));
                                                } else if (ev instanceof AgentEvent.ToolResult tr) {
                                                    captured.add(
                                                            new Message.ToolResultMessage(
                                                                    conv.id().value(),
                                                                    tr.toolName(),
                                                                    tr.result(),
                                                                    Instant.ofEpochMilli(
                                                                            seq[0]++)));
                                                } else if (ev instanceof AgentEvent.Token tk) {
                                                    assistantText.append(tk.delta());
                                                } else if (ev instanceof AgentEvent.Completed) {
                                                    String text = assistantText.toString();
                                                    if (!text.isBlank()) {
                                                        captured.add(
                                                                new Message.AssistantMessage(
                                                                        conv.id().value(),
                                                                        text,
                                                                        Instant.ofEpochMilli(
                                                                                seq[0]++)));
                                                    }
                                                    List<Message> messages = List.copyOf(captured);
                                                    AgentState next =
                                                            conv.agentState()
                                                                    .incStep()
                                                                    .withStatus("IDLE");
                                                    return repository
                                                            .finishTurn(conv.id(), messages, next)
                                                            .doOnSuccess(
                                                                    ignored ->
                                                                            afterCommit(
                                                                                    conv.id(),
                                                                                    messages.size(),
                                                                                    userId,
                                                                                    userInput,
                                                                                    text))
                                                            .thenReturn(ev);
                                                }
                                                return Mono.just(ev);
                                            });
                    return persistUser.thenMany(events);
                });
    }

    private void afterCommit(
            ConversationId id, int count, String userId, String userInput, String text) {
        if (outboxStore != null) {
            outboxStore.enqueue(OutboxEvent.of(id.value(), "MESSAGES_APPEND", "count=" + count));
            outboxStore.enqueue(OutboxEvent.of(id.value(), "AGENT_STATE_UPDATE", "status=IDLE"));
        }
        if (text.isBlank()) return;
        // Memory extraction is optional and must not delay a committed turn.
        Mono.defer(() -> memoryExtractor.extract(userInput, text, userId))
                .flatMapMany(Flux::fromIterable)
                .concatMap(fact -> memoryService.save(userId, fact))
                .timeout(EXTRACTION_TIMEOUT)
                .doOnError(
                        e -> log.warn("Skipping memory extraction after commit: {}", e.toString()))
                .onErrorResume(e -> Mono.empty())
                .subscribe();
    }

    private Conversation createConversation(String userId, ConversationId id) {
        return new Conversation(id, userId, null, AgentState.initial("seek-agent"));
    }

    /** 便捷方法：为未指定会话的场景生成新会话标识。 */
    public ConversationId newConversationId() {
        return new ConversationId(UUID.randomUUID().toString());
    }

    /**
     * 请求停止某会话当前正在执行的一轮。
     *
     * <p>只负责转发到编排层（那里才知道 agent 与 (userId, sessionId) 的对应关系）； 真正的中断标志由 AgentScope 在 ReAct
     * 循环的下一轮迭代处检查并生效。
     *
     * @return true 表示确实中断了一个在跑的轮次
     */
    public boolean cancelTurn(String conversationId) {
        if (orchestration.cancel(conversationId)) {
            return true;
        }
        // The turn may be running on another replica. Publish the command there and let
        // TurnCommandListener interrupt it; best effort, since the local pod cannot confirm.
        if (commandBus != null && conversationId != null) {
            commandBus.publishCancel(conversationId);
            return true;
        }
        return false;
    }

    // ===================== 历史记录查询（侧边栏用） =====================

    /** 列出某用户的所有会话概要（用于左侧历史栏）。 */
    public Flux<ConversationSummary> listConversations(String userId) {
        return repository.findByUserId(userId).map(this::summarize);
    }

    /** 获取某个会话的完整消息（点击历史项后回填聊天区）；仅供已认证且归属匹配的用户。 */
    public Mono<ConversationDetail> getConversationForUser(ConversationId id, String userId) {
        return repository
                .findByIdForUser(id, userId)
                .map(
                        conv -> {
                            var messages =
                                    conv.messages().stream()
                                            .map(
                                                    m ->
                                                            switch (m) {
                                                                case Message.UserMessage um ->
                                                                        new MessageDto(
                                                                                "user",
                                                                                um.content(),
                                                                                null,
                                                                                null);
                                                                case Message.AssistantMessage am ->
                                                                        new MessageDto(
                                                                                "assistant",
                                                                                am.content(),
                                                                                null,
                                                                                null);
                                                                case Message.ToolCallMessage tm ->
                                                                        new MessageDto(
                                                                                "tool_call",
                                                                                null,
                                                                                tm.toolName(),
                                                                                tm.arguments());
                                                                case Message.ToolResultMessage rm ->
                                                                        new MessageDto(
                                                                                "tool_result",
                                                                                rm.result(),
                                                                                rm.toolName(),
                                                                                null);
                                                            })
                                            .toList();
                            return new ConversationDetail(conv.id().value(), messages);
                        });
    }

    private ConversationSummary summarize(Conversation conv) {
        String title =
                conv.messages().stream()
                        .filter(m -> m instanceof Message.UserMessage)
                        .map(m -> ((Message.UserMessage) m).content())
                        .findFirst()
                        .orElse("(空会话)");
        String preview = title.length() > 28 ? title.substring(0, 28) + "…" : title;
        return new ConversationSummary(
                conv.id().value(), preview, conv.lastUpdated().toEpochMilli());
    }

    /** 会话概要 DTO（侧边栏）。 */
    public record ConversationSummary(String conversationId, String title, long updatedAt) {}

    /** 会话详情 DTO（含消息列表）。 */
    public record ConversationDetail(String conversationId, java.util.List<MessageDto> messages) {}

    /** 单条消息 DTO。 */
    public record MessageDto(String type, String content, String toolName, String arguments) {}
}
