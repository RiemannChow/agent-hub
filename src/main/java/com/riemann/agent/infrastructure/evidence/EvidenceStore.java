package com.riemann.agent.infrastructure.evidence;

import java.util.List;
import java.util.Optional;

/** Storage SPI for evidence graphs; all lookups are scoped by the authenticated user. */
public interface EvidenceStore {

    void save(EvidenceGraph graph);

    Optional<EvidenceGraph> find(String graphId, String userId);

    List<EvidenceGraph> listByRun(String runId, String userId);
}
