package com.riemann.agent.infrastructure.cache;

import com.riemann.agent.infrastructure.evidence.EvidenceGraph;
import java.util.List;
import java.util.TreeSet;

/** Evidence card carried with a cached answer, frozen at the time the answer was generated. */
public record EvidenceCard(
        String graphId, List<String> refIds, List<String> tables, String dataSnapshotHash) {

    public EvidenceCard {
        refIds = refIds == null ? List.of() : List.copyOf(refIds);
        tables = tables == null ? List.of() : List.copyOf(new TreeSet<>(tables));
        graphId = graphId == null ? "" : graphId;
        dataSnapshotHash = dataSnapshotHash == null ? "" : dataSnapshotHash;
    }

    /** Builds a card from an existing evidence graph without mutating it. */
    public static EvidenceCard from(EvidenceGraph graph) {
        if (graph == null) {
            return new EvidenceCard("", List.of(), List.of(), "");
        }
        List<String> refIds = graph.refs().stream().map(ref -> ref.refId()).toList();
        List<String> tables = graph.refs().stream().map(ref -> ref.table()).filter(table -> !table.isBlank()).toList();
        String hash = graph.refs().isEmpty() ? "" : graph.refs().get(0).dataSnapshotHash();
        return new EvidenceCard(graph.graphId(), refIds, tables, hash);
    }
}
