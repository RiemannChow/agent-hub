package com.riemann.agent.infrastructure.inmemory;

import static org.assertj.core.api.Assertions.assertThat;

import com.riemann.agent.domain.*;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class InMemoryConversationRepositoryTest {
    @Test
    void saveAndAppendDoNotDuplicateOrExposeMutableHistory() {
        var repo = new InMemoryConversationRepository();
        var id = new ConversationId("thread");
        var c = new Conversation(id, "alice", null, null);
        for (int turn = 1; turn <= 2; turn++) {
            var question = new Message.UserMessage("thread", "question " + turn, Instant.now());
            c.addMessage(question);
            repo.save(c).then(repo.appendMessages(id, List.of(question))).block();
            assertThat(c.messages()).hasSize(turn * 2 - 1);
            var reply = new Message.AssistantMessage("thread", "reply " + turn, Instant.now());
            repo.appendMessages(id, List.of(reply)).block();
            c = repo.findById(id).block();
            assertThat(c.messages()).hasSize(turn * 2);
            assertThat(c.messages().subList(2 * turn - 2, 2 * turn))
                    .containsExactly(question, reply);
        }
        c.addMessage(new Message.UserMessage("thread", "unsaved", Instant.now()));
        assertThat(repo.findByUserId("alice").blockFirst().messages()).hasSize(4);
    }
}
