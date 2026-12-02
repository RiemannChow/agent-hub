package com.riemann.agent.infrastructure.mcp;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Minimal MCP JSON-RPC 2.0 handler for {@code tools/list} and {@code tools/call}. */
public class McpProtocolHandler {

    public record JsonRpcRequest(
            String jsonrpc, String id, String method, Map<String, Object> params) {

        public JsonRpcRequest {
            params = params == null ? Map.of() : Map.copyOf(params);
        }
    }

    public record JsonRpcError(int code, String message) {}

    public record JsonRpcResponse(String jsonrpc, String id, Object result, JsonRpcError error) {

        static JsonRpcResponse success(String id, Object result) {
            return new JsonRpcResponse("2.0", id, result, null);
        }

        static JsonRpcResponse failure(String id, int code, String message) {
            return new JsonRpcResponse("2.0", id, null, new JsonRpcError(code, message));
        }
    }

    private final McpBridgeService bridge;

    public McpProtocolHandler(McpBridgeService bridge) {
        this.bridge = bridge;
    }

    public JsonRpcResponse handle(JsonRpcRequest request, String userId) {
        if (request == null) {
            return JsonRpcResponse.failure(null, -32600, "request is required");
        }
        if (!"2.0".equals(request.jsonrpc())) {
            return JsonRpcResponse.failure(request.id(), -32600, "jsonrpc must be 2.0");
        }
        return switch (request.method() == null ? "" : request.method()) {
            case "tools/list" -> JsonRpcResponse.success(
                    request.id(), Map.of("tools", bridge.allTools(userId)));
            case "tools/call" -> call(request, userId);
            default -> JsonRpcResponse.failure(
                    request.id(), -32601, "Unsupported MCP method: " + request.method());
        };
    }

    private JsonRpcResponse call(JsonRpcRequest request, String userId) {
        Object rawName = request.params().get("name");
        if (!(rawName instanceof String name) || name.isBlank()) {
            return JsonRpcResponse.failure(request.id(), -32602, "params.name is required");
        }
        Object rawArguments = request.params().get("arguments");
        if (rawArguments != null && !(rawArguments instanceof Map)) {
            return JsonRpcResponse.failure(request.id(), -32602, "params.arguments must be an object");
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> arguments =
                rawArguments == null ? Map.of() : (Map<String, Object>) rawArguments;
        McpBridgeService.Invocation invocation = bridge.invoke(name, userId, arguments);
        Map<String, Object> content = new LinkedHashMap<>();
        content.put("type", "text");
        content.put("text", invocation.ok() ? invocation.text() : invocation.error());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("content", List.of(content));
        result.put("isError", !invocation.ok());
        return JsonRpcResponse.success(request.id(), result);
    }
}
