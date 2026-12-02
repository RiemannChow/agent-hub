package com.riemann.agent.infrastructure.evidence;

import java.time.Instant;
import java.util.List;

/**
 * One auditable link between an answer value and the data that produced it.
 *
 * <p>The reference records the query, the source relation and a hash of the data snapshot, so a
 * reader can click a number in the answer and see exactly which rows backed it at that point in
 * time.
 */
public record EvidenceRef(
        String refId,
        String claimId,
        String toolName,
        String sourceType,
        String table,
        String sql,
        List<String> rowIds,
        String column,
        String value,
        String dataSnapshotHash,
        Instant observedAt) {

    public EvidenceRef {
        if (refId == null || refId.isBlank()) {
            throw new IllegalArgumentException("refId must not be blank");
        }
        rowIds = rowIds == null ? List.of() : List.copyOf(rowIds);
        table = table == null ? "" : table;
        sql = sql == null ? "" : sql;
        column = column == null ? "" : column;
        value = value == null ? "" : value;
        dataSnapshotHash = dataSnapshotHash == null ? "" : dataSnapshotHash;
        observedAt = observedAt == null ? Instant.now() : observedAt;
    }
}
