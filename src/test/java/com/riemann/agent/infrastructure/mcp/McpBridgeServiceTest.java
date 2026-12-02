package com.riemann.agent.infrastructure.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.riemann.agent.infrastructure.mcp.McpBridgeService.Invocation;
import com.riemann.agent.infrastructure.mcp.McpBridgeService.ToolInvoker;
import com.riemann.agent.infrastructure.mcp.McpProtocolHandler.JsonRpcRequest;
import com.riemann.agent.infrastructure.mcp.McpProtocolHandler.JsonRpcResponse;
import com.riemann.agent.infrastructure.mcp.ToolGrayPolicy.GrayRule;
import com.riemann.agent.infrastructure.toolkit.registry.BuiltInToolDescriptors;
import com.riemann.agent.infrastructure.toolkit.registry.InMemoryToolRegistry;
import com.riemann.agent.infrastructure.toolkit.registry.ToolDescriptor;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class McpBridgeServiceTest {

    private InMemoryToolRegistry registry() {
        InMemoryToolRegistry registry = new InMemoryToolRegistry();
        BuiltInToolDescriptors.registerAll(registry);
        return registry;
    }

    private McpBridgeService service(
            InMemoryToolRegistry registry, McpServerRegistry servers, ToolGrayPolicy policy) {
        return new McpBridgeService(registry, servers, policy);
    }

    @Test
    void exposesAllFourteenBuiltInToolsAsMcpDescriptors() {
        McpBridgeService bridge =
                service(registry(), new InMemoryMcpServerRegistry(), ToolGrayPolicy.none());

        List<McpToolDescriptor> tools = bridge.localTools("u1");

        assertEquals(14, tools.size());
        assertTrue(tools.stream().anyMatch(tool -> tool.name().equals("seek_sql_query")));
        assertTrue(
                tools.stream()
                        .allMatch(
                                tool ->
                                        McpToolDescriptor.SOURCE_LOCAL.equals(tool.source())
                                                && tool.inputSchema().containsKey("properties")));
    }

    @Test
    void grayPolicyPinsAVersionPerUser() {
        InMemoryToolRegistry registry = registry();
        registry.register(
                new ToolDescriptor(
                        "seek_sql_query",
                        "2.0.0",
                        "1.0.0",
                        ToolDescriptor.Risk.LOW,
                        ToolDescriptor.SideEffect.READ,
                        ToolDescriptor.Status.DEPRECATED,
                        "agent-hub",
                        "canary"));
        McpServerRegistry servers = new InMemoryMcpServerRegistry();

        McpBridgeService canary =
                service(
                        registry,
                        servers,
                        new ToolGrayPolicy(List.of(new GrayRule("seek_sql_query", "2.0.0", 100))));
        McpBridgeService stable =
                service(
                        registry,
                        servers,
                        new ToolGrayPolicy(List.of(new GrayRule("seek_sql_query", "2.0.0", 0))));

        assertEquals("2.0.0", canary.localTool("seek_sql_query", "u1").orElseThrow().version());
        assertEquals("1.0.0", stable.localTool("seek_sql_query", "u1").orElseThrow().version());
        assertEquals(
                ToolGrayPolicy.bucket("seek_sql_query", "u1"),
                ToolGrayPolicy.bucket("seek_sql_query", "u1"));
        assertEquals("canary-bucket", canary.rollout("u1").stream()
                .filter(decision -> decision.toolName().equals("seek_sql_query"))
                .findFirst()
                .orElseThrow()
                .rule());
    }

    @Test
    void externalToolsAreFederatedIntoA2ASkillsAndScopedToTheirOwner() {
        McpServerRegistry servers = new InMemoryMcpServerRegistry();
        McpBridgeService bridge = service(registry(), servers, ToolGrayPolicy.none());
        bridge.registerServer(
                new McpServerRegistration(
                        "docs", "https://mcp.example.com", "u1", true, "docs server", List.of()));
        bridge.advertiseTools(
                "docs",
                "u1",
                List.of(
                        new McpToolDescriptor(
                                "ext.search",
                                "search docs",
                                Map.of("type", "object"),
                                "1.2.0",
                                McpToolDescriptor.SOURCE_EXTERNAL,
                                "")));

        McpBridgeService.FederationView view = bridge.federate("u1");

        assertTrue(view.tools().stream().anyMatch(tool -> tool.name().equals("ext.search")));
        assertTrue(
                view.skills().stream()
                        .anyMatch(skill -> skill.id().equals("mcp-ext:docs:ext.search")));
        assertEquals("external", view.sourceByTool().get("ext.search"));
        assertTrue(bridge.federate("u2").tools().stream()
                .noneMatch(tool -> tool.name().equals("ext.search")));
        assertThrows(
                IllegalArgumentException.class,
                () -> bridge.advertiseTools("docs", "u2", List.of()));
    }

    @Test
    @SuppressWarnings("unchecked")
    void protocolHandlerListsToolsAndDispatchesCalls() {
        List<String> calls = new ArrayList<>();
        ToolInvoker invoker =
                (name, version, args) -> {
                    calls.add(name + "@" + version + ":" + args.get("q"));
                    return Invocation.accepted("ok");
                };
        McpBridgeService bridge =
                new McpBridgeService(
                        registry(), new InMemoryMcpServerRegistry(), ToolGrayPolicy.none(), invoker);
        McpProtocolHandler handler = new McpProtocolHandler(bridge);

        JsonRpcResponse list =
                handler.handle(new JsonRpcRequest("2.0", "1", "tools/list", Map.of()), "u1");
        assertNull(list.error());
        Map<String, Object> listResult = (Map<String, Object>) list.result();
        assertEquals(14, ((List<?>) listResult.get("tools")).size());

        JsonRpcResponse call =
                handler.handle(
                        new JsonRpcRequest(
                                "2.0",
                                "2",
                                "tools/call",
                                Map.of("name", "seek_sql_query", "arguments", Map.of("q", "books"))),
                        "u1");
        assertNull(call.error());
        assertEquals(List.of("seek_sql_query@1.0.0:books"), calls);

        JsonRpcResponse unsupported =
                handler.handle(new JsonRpcRequest("2.0", "3", "resources/list", Map.of()), "u1");
        assertEquals(-32601, unsupported.error().code());
        JsonRpcResponse unknown =
                handler.handle(
                        new JsonRpcRequest("2.0", "4", "tools/call", Map.of("name", "missing")), "u1");
        Map<String, Object> unknownResult = (Map<String, Object>) unknown.result();
        assertEquals(Boolean.TRUE, unknownResult.get("isError"));
        assertTrue(calls.size() == 1);
    }
}
