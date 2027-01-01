package com.riemann.agent.infrastructure.seekdb;

import java.util.List;
import java.util.Locale;
import org.springframework.jdbc.core.JdbcTemplate;

/** Idempotent bootstrap and additive upgrade for the first version of memory storage. */
final class MemorySchemaV1 {
    private MemorySchemaV1() {}

    static void migrate(JdbcTemplate jdbc) {
        List<String> columns =
                jdbc
                        .queryForList(
                                "SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'memory'",
                                String.class)
                        .stream()
                        .map(name -> name.toLowerCase(Locale.ROOT))
                        .toList();
        if (columns.isEmpty()) {
            jdbc.execute(
                    """
                CREATE TABLE IF NOT EXISTS memory (
                    id          VARCHAR(36)  PRIMARY KEY,
                    user_id     VARCHAR(64)  NOT NULL,
                    content     TEXT         NOT NULL,
                    created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    embedding   VECTOR(256) NULL,
                    content_hash VARCHAR(64) NULL,
                    INDEX idx_memory_user (user_id, created_at),
                    UNIQUE KEY uk_user_hash (user_id, content_hash)
                )
                """);

            return;
        }
        if (!columns.contains("embedding")) {
            jdbc.execute("ALTER TABLE memory ADD COLUMN embedding VECTOR(256) NULL");
        }
        if (!columns.contains("content_hash")) {
            jdbc.execute("ALTER TABLE memory ADD COLUMN content_hash VARCHAR(64) NULL");
        }
        List<String> key =
                jdbc.queryForList(
                        "SELECT COLUMN_NAME FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() "
                                + "AND TABLE_NAME = 'memory' AND INDEX_NAME = 'uk_user_hash' AND NON_UNIQUE = 0 ORDER BY SEQ_IN_INDEX",
                        String.class);
        if (key.isEmpty()) {
            jdbc.execute("ALTER TABLE memory ADD UNIQUE KEY uk_user_hash (user_id, content_hash)");
        } else if (!key.stream()
                .map(name -> name.toLowerCase(Locale.ROOT))
                .toList()
                .equals(List.of("user_id", "content_hash"))) {
            throw new IllegalStateException("Unexpected uk_user_hash definition in memory");
        }
    }
}
