package com.riemann.agent.infrastructure.mcp;

import com.riemann.agent.infrastructure.toolkit.registry.ToolRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Wires the MCP bridge on top of the existing versioned tool registry. */
@Configuration
public class McpBridgeConfig {

    @Bean
    public McpServerRegistry mcpServerRegistry() {
        return new InMemoryMcpServerRegistry();
    }

    @Bean
    public ToolGrayPolicy mcpToolGrayPolicy() {
        return ToolGrayPolicy.none();
    }

    @Bean
    public McpBridgeService mcpBridgeService(
            ToolRegistry toolRegistry, McpServerRegistry serverRegistry, ToolGrayPolicy policy) {
        return new McpBridgeService(toolRegistry, serverRegistry, policy);
    }

    @Bean
    public McpProtocolHandler mcpProtocolHandler(McpBridgeService bridge) {
        return new McpProtocolHandler(bridge);
    }
}
