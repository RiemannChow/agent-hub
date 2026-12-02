package com.riemann.agent.infrastructure.evidence;

import java.util.List;

/** Application-facing facade for recording and querying evidence graphs. */
public class EvidenceService {

    private final EvidenceExtractor extractor;
    private final EvidenceStore store;

    public EvidenceService(EvidenceExtractor extractor, EvidenceStore store) {
        this.extractor = extractor;
        this.store = store;
    }

    public EvidenceGraph record(
            String runId,
            String userId,
            String question,
            String toolName,
            String arguments,
            String result) {
        EvidenceGraph graph =
                extractor.extract(runId, userId, question, toolName, arguments, result);
        store.save(graph);
        return graph;
    }

    public EvidenceGraph view(String graphId, String userId) {
        return store.find(graphId, userId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown evidence graph: " + graphId));
    }

    public List<EvidenceGraph> byRun(String runId, String userId) {
        return List.copyOf(store.listByRun(runId, userId));
    }

    public EvidenceExtractor.AnswerDiff diff(String question, String answerA, String answerB) {
        return extractor.diff(question, answerA, answerB);
    }
}
