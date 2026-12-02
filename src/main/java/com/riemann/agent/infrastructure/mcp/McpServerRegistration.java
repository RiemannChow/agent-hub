package com.riemann.agent.infrastructure.mcp;

import java.net.URI;
import java.util.List;

/** Registration of one external MCP server, owned by a single user. */
public record McpServerRegistration(
        String id,
        String endpoint,
        String userId,
        boolean enabled,
        String description,
        List<McpToolDescriptor> tools) {

    public McpServerRegistration {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("server id must not be blank");
        }
        if (endpoint == null || endpoint.isBlank()) {
            throw new IllegalArgumentException("server endpoint must not be blank");
        }
        URI uri = URI.create(endpoint);
        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
            throw new IllegalArgumentException("server endpoint must be http or https");
        }
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("userId must not be blank");
        }
        description = description == null ? "" : description;
        tools = tools == null ? List.of() : List.copyOf(tools);
    }

    public McpServerRegistration withEnabled(boolean value) {
        return new McpServerRegistration(id, endpoint, userId, value, description, tools);
    }

    public McpServerRegistration withTools(List<McpToolDescriptor> next) {
        return new McpServerRegistration(id, endpoint, userId, enabled, description, next);
    }
}
