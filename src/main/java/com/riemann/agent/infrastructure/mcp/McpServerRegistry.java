package com.riemann.agent.infrastructure.mcp;

import java.util.List;
import java.util.Optional;

/** User-scoped SPI for registered external MCP servers. */
public interface McpServerRegistry {

    void register(McpServerRegistration registration);

    Optional<McpServerRegistration> find(String id, String userId);

    List<McpServerRegistration> list(String userId);

    void remove(String id, String userId);
}
