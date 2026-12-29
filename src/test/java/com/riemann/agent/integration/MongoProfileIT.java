package com.riemann.agent.integration;

import static org.assertj.core.api.Assertions.assertThat;

import com.riemann.agent.domain.AgentOrchestrationService;
import com.riemann.agent.domain.AgentPersona;
import com.riemann.agent.domain.AgentState;
import com.riemann.agent.domain.Conversation;
import com.riemann.agent.domain.ConversationId;
import com.riemann.agent.domain.ConversationRepository;
import com.riemann.agent.domain.Memory;
import com.riemann.agent.domain.MemoryRepository;
import com.riemann.agent.domain.Message;
import com.riemann.agent.infrastructure.nacos.NacosAgentRegistry;
import com.riemann.agent.infrastructure.seekdb.LocalEmbedder;
import io.agentscope.core.tool.Toolkit;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MongoDBContainer;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "agent.model.api-key=it-dummy-key", "agent.model.base-url=http://127.0.0.1:1",
            "agent.a2a.auth.shared-secret=it-shared-secret", "agent.a2a.client.enabled=false",
            "spring.cloud.nacos.discovery.enabled=false", "agent.probe.enabled=false"
        })
@ActiveProfiles("mongo")
class MongoProfileIT {
    private static MongoDBContainer mongo;
    @MockBean NacosAgentRegistry registry;
    @Autowired ConversationRepository conversations;
    @Autowired MemoryRepository memories;
    @Autowired AgentOrchestrationService orchestration;
    @Autowired Toolkit toolkit;

    @DynamicPropertySource
    static void connection(DynamicPropertyRegistry registry) {
        String uri = System.getenv("IT_MONGO_URI");
        if (uri == null || uri.isBlank()) {
            mongo = new MongoDBContainer("mongo:7");
            mongo.start();
            registry.add("spring.data.mongodb.uri", mongo::getReplicaSetUrl);
        } else registry.add("spring.data.mongodb.uri", () -> uri);
    }

    @AfterAll
    static void shutdown() {
        if (mongo != null) mongo.stop();
    }

    @Test
    void loadsRuntimeAndPersistsTwoTurnsWithoutJdbc() {
        assertThat(orchestration).isNotNull();
        assertThat(toolkit.getToolNames()).contains("save_memory").doesNotContain("seek_sql_query");
        String user = UUID.randomUUID().toString();
        ConversationId id = new ConversationId(UUID.randomUUID().toString());
        Conversation conversation =
                new Conversation(
                        id,
                        user,
                        new AgentPersona("assistant", "chat", "text"),
                        AgentState.initial("mongo"));
        Instant now = Instant.ofEpochMilli(123456);
        for (int i = 0; i < 2; i++) {
            Message prompt = new Message.UserMessage(id.value(), "q" + i, now);
            conversation.addMessage(prompt);
            conversations.save(conversation).block();
            conversations.appendMessages(id, List.of(prompt)).block();
            conversations
                    .appendMessages(
                            id, List.of(new Message.AssistantMessage(id.value(), "a" + i, now)))
                    .block();
            conversations.updateAgentState(id, conversation.agentState().incStep()).block();
            conversation = conversations.findById(id).block();
        }
        assertThat(conversation.agentState().stepCount()).isEqualTo(2);
        assertThat(conversations.findByUserId(user).single().block().messages())
                .containsExactly(
                        new Message.UserMessage(id.value(), "q0", now),
                                new Message.AssistantMessage(id.value(), "a0", now),
                        new Message.UserMessage(id.value(), "q1", now),
                                new Message.AssistantMessage(id.value(), "a1", now));
    }

    @Test
    void scoresUpdatesAndTrimsMemoriesPerUser() {
        String user = UUID.randomUUID().toString();
        String query = LocalEmbedder.embedToSql("green tea");
        Instant now = Instant.now();
        memories.save(new Memory(user + "1", user, "green tea", now)).block();
        memories.save(new Memory(user + "2", user, "coffee", now.plusSeconds(1))).block();
        memories.save(new Memory(user + "3", user + "other", "green tea", now)).block();
        assertThat(memories.nearest(user, query).block().memory().id()).isEqualTo(user + "1");
        memories.updateContent(user + "2", "green tea", query).block();
        assertThat(memories.semanticRecall(user, query, 5, 0.01).count().block()).isEqualTo(2L);
        memories.trimTo(user, 1).block();
        assertThat(memories.recent(user, 5).single().block().id()).isEqualTo(user + "2");
        assertThat(memories.recent(user + "other", 5).single().block().id()).isEqualTo(user + "3");
    }
}
