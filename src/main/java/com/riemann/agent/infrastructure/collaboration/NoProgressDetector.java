package com.riemann.agent.infrastructure.collaboration;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Detects retries that keep producing the same output instead of advancing the task. */
public class NoProgressDetector {

    private final Map<String, String> lastByNode = new HashMap<>();

    /** Returns true when this node already produced the same comparable output. */
    public boolean observe(String nodeId, String output) {
        String normalized = output == null ? "" : output.trim().toLowerCase(Locale.ROOT);
        String previous = lastByNode.put(nodeId, normalized);
        return previous != null && previous.equals(normalized);
    }
}
