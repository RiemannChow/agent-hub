package com.riemann.agent.infrastructure.seekdb;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

import com.riemann.agent.domain.Conversation;
import com.riemann.agent.domain.ConversationId;
import com.riemann.agent.domain.ConversationPreview;
import com.riemann.agent.domain.Message;
import com.riemann.agent.infrastructure.seekdb.sql.SqlGuard;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.PlatformTransactionManager;
import reactor.test.StepVerifier;

class HistoryPageTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final SeekDbConversationRepository repository =
            new SeekDbConversationRepository(
                    jdbc, mock(SqlGuard.class), mock(PlatformTransactionManager.class));

    @Test
    void scopedPageNeedsOnlyOneQuery() {
        var row = new ConversationPreview("a", "hello", 123L);
        doReturn(java.util.Collections.nCopies(40, row))
                .when(jdbc)
                .query(anyString(), any(RowMapper.class), any(Object[].class));
        StepVerifier.create(repository.history("alice", 40, 124L, "b", "hello"))
                .expectNextCount(40)
                .verifyComplete();
        var sql = ArgumentCaptor.forClass(String.class);
        var args = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).query(sql.capture(), any(RowMapper.class), args.capture());
        verifyNoMoreInteractions(jdbc);
        assertThat(sql.getValue())
                .contains(
                        "user_id = ?",
                        "conversation_id < ?",
                        "updated_at DESC, conversation_id DESC LIMIT ?")
                .doesNotContain("message", "alice", "hello");
        assertThat(List.of(args.getValue())).contains("alice", "b", "hello", 40);
    }

    @Test
    void indexUserTextWithoutAssistantMessages() {
        var c =
                new Conversation(new ConversationId("c"), "alice", null, null)
                        .addMessage(new Message.UserMessage("c", "subject", Instant.now()))
                        .addMessage(new Message.AssistantMessage("c", "reply", Instant.now()))
                        .addMessage(new Message.UserMessage("c", "next", Instant.now()));
        StepVerifier.create(repository.save(c)).verifyComplete();
        var args = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).update(contains("content = VALUES(content)"), args.capture());
        assertThat(List.of(args.getValue()))
                .contains("subject", "subject\nnext")
                .doesNotContain("reply");
        assertThat(ConversationPreview.searchableText("🌊".repeat(17000)))
                .isEqualTo("🌊".repeat(16383));
    }
}
