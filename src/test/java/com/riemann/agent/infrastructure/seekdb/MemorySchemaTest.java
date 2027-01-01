package com.riemann.agent.infrastructure.seekdb;

import static org.mockito.Mockito.*;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import reactor.test.StepVerifier;

class MemorySchemaTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final SeekDbMemoryRepository repository = new SeekDbMemoryRepository(jdbc);

    @Test
    void bootstrapEmptySchema() {
        repository.migrateSchema();
        verify(jdbc).execute(contains("CREATE TABLE IF NOT EXISTS memory"));
        verify(jdbc, never()).execute(contains("ALTER TABLE"));
    }

    @Test
    void upgradeOnlyMissingParts() {
        when(jdbc.queryForList(contains("COLUMNS"), eq(String.class)))
                .thenReturn(List.of("id", "embedding"));
        repository.migrateSchema();
        verify(jdbc).execute(contains("ADD COLUMN content_hash"));
        verify(jdbc).execute(contains("ADD UNIQUE KEY"));
        verify(jdbc, never()).execute(contains("ADD COLUMN embedding"));
    }

    @Test
    void currentSchemaAndRepeatedRecallNeedNoDdl() {
        when(jdbc.queryForList(contains("COLUMNS"), eq(String.class)))
                .thenReturn(List.of("embedding", "content_hash"));
        when(jdbc.queryForList(contains("STATISTICS"), eq(String.class)))
                .thenReturn(List.of("user_id", "content_hash"));
        repository.migrateSchema();
        for (int i = 0; i < 2; i++) {
            StepVerifier.create(
                            repository
                                    .semanticRecall("u", "[]", 4, 1.5)
                                    .switchIfEmpty(repository.recent("u", 4)))
                    .verifyComplete();
        }
        verify(jdbc, never()).execute(anyString());
        verify(jdbc, times(4)).query(anyString(), any(RowMapper.class), any(Object[].class));
    }

    @Test
    void deferAnUnavailableConnectionAndResumeOnce() {
        when(jdbc.queryForList(contains("COLUMNS"), eq(String.class)))
                .thenThrow(new org.springframework.jdbc.CannotGetJdbcConnectionException("offline"))
                .thenReturn(List.of());
        repository.migrateSchema();
        StepVerifier.create(repository.backfillNullEmbeddings()).verifyComplete();
        verify(jdbc, never()).execute(anyString());
        StepVerifier.create(repository.resumeMigration()).verifyComplete();
        repository.retryDeferredMigration();
        verify(jdbc, times(2)).queryForList(contains("COLUMNS"), eq(String.class));
        verify(jdbc).execute(contains("CREATE TABLE"));
        verify(jdbc).update(contains("DELETE t1"));
    }

    @Test
    void schemaErrorsAreNotTreatedAsAnOfflineDatabase() {
        doThrow(new org.springframework.dao.DataIntegrityViolationException("invalid schema"))
                .when(jdbc)
                .execute(anyString());
        org.assertj.core.api.Assertions.assertThatThrownBy(repository::migrateSchema)
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
    }
}
