package com.riemann.agent.infrastructure.mcp;

import java.util.Map;

/** MCP {@code tools/list} descriptor for one tool exposed by the bridge. */
public record McpToolDescriptor(
        String name,
        String description,
        Map<String, Object> inputSchema,
        String version,
        String source,
        String serverId) {

    public static final String SOURCE_LOCAL = "local";
    public static final String SOURCE_EXTERNAL = "external";

    public McpToolDescriptor {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("tool name must not be blank");
        }
        description = description == null ? "" : description;
        inputSchema = inputSchema == null ? Map.of() : Map.copyOf(inputSchema);
        version = version == null || version.isBlank() ? "1.0.0" : version;
        source = source == null || source.isBlank() ? SOURCE_LOCAL : source;
        serverId = serverId == null ? "" : serverId;
    }
}
