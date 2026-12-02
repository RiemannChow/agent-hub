package com.riemann.agent.infrastructure.evidence;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the evidence-graph foundation as a behaviour-neutral slice. */
@Configuration
public class EvidenceConfig {

    @Bean
    public EvidenceExtractor evidenceExtractor() {
        return new EvidenceExtractor();
    }

    @Bean
    public EvidenceStore evidenceStore() {
        return new InMemoryEvidenceStore(256);
    }

    @Bean
    public EvidenceService evidenceService(EvidenceExtractor extractor, EvidenceStore store) {
        return new EvidenceService(extractor, store);
    }
}
