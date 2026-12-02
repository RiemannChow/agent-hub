package com.riemann.agent.infrastructure.feedback;

import java.util.List;

/** User-scoped SPI for generated evaluation cases. */
public interface EvalCaseStore {

    void save(EvalCase evalCase);

    List<EvalCase> list(String userId);
}
