package com.riemann.agent.presentation;

import com.riemann.agent.auth.AuthenticatedUser;
import com.riemann.agent.infrastructure.mcp.McpBridgeService;
import com.riemann.agent.infrastructure.mcp.McpProtocolHandler;
import com.riemann.agent.infrastructure.mcp.McpServerRegistration;
import com.riemann.agent.infrastructure.mcp.McpToolDescriptor;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/** HTTP surface for the MCP bridge, external server registrations and A2A federation. */
@RestController
@RequestMapping("/api/agent/mcp")
public class McpBridgeController {

    private final McpBridgeService bridge;
    private final McpProtocolHandler protocol;

    public McpBridgeController(McpBridgeService bridge, McpProtocolHandler protocol) {
        this.bridge = bridge;
        this.protocol = protocol;
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public Mono<ResponseEntity<String>> invalid(IllegalArgumentException error) {
        return Mono.just(ResponseEntity.badRequest().body(error.getMessage()));
    }

    @GetMapping("/tools")
    public Mono<List<McpToolDescriptor>> tools(ServerWebExchange exchange) {
        return Mono.fromCallable(() -> bridge.allTools(AuthenticatedUser.require(exchange)));
    }

    @GetMapping("/tools/{name}")
    public Mono<McpToolDescriptor> tool(
            @PathVariable String name, ServerWebExchange exchange) {
        return Mono.fromCallable(
                () ->
                        bridge.localTool(name, AuthenticatedUser.require(exchange))
                                .orElseThrow(
                                        () ->
                                                new IllegalArgumentException(
                                                        "Unknown local tool: " + name)));
    }

    @PostMapping("/jsonrpc")
    public Mono<McpProtocolHandler.JsonRpcResponse> jsonrpc(
            @RequestBody McpProtocolHandler.JsonRpcRequest request, ServerWebExchange exchange) {
        return Mono.just(protocol.handle(request, AuthenticatedUser.require(exchange)));
    }

    @GetMapping("/servers")
    public Mono<List<McpServerRegistration>> servers(ServerWebExchange exchange) {
        return Mono.fromCallable(() -> bridge.servers(AuthenticatedUser.require(exchange)));
    }

    @PostMapping("/servers")
    public Mono<McpServerRegistration> register(
            @RequestBody McpServerRegistration request, ServerWebExchange exchange) {
        String userId = AuthenticatedUser.require(exchange);
        return Mono.fromCallable(
                () -> {
                    McpServerRegistration server =
                            request.userId() == null || request.userId().isBlank()
                                    ? new McpServerRegistration(
                                            request.id(),
                                            request.endpoint(),
                                            userId,
                                            request.enabled(),
                                            request.description(),
                                            request.tools())
                                    : request;
                    if (!userId.equals(server.userId())) {
                        throw new IllegalArgumentException("Server owner does not match the caller");
                    }
                    bridge.registerServer(server);
                    return server;
                });
    }

    @PutMapping("/servers/{id}/tools")
    public Mono<List<McpToolDescriptor>> advertise(
            @PathVariable String id,
            @RequestBody List<McpToolDescriptor> tools,
            ServerWebExchange exchange) {
        String userId = AuthenticatedUser.require(exchange);
        return Mono.fromCallable(
                () -> {
                    bridge.advertiseTools(id, userId, tools);
                    return bridge.externalTools(userId).stream()
                            .filter(tool -> id.equals(tool.serverId()))
                            .toList();
                });
    }

    @DeleteMapping("/servers/{id}")
    public Mono<ResponseEntity<Void>> remove(
            @PathVariable String id, ServerWebExchange exchange) {
        String userId = AuthenticatedUser.require(exchange);
        return Mono.fromCallable(
                () -> {
                    bridge.removeServer(id, userId);
                    return ResponseEntity.noContent().<Void>build();
                });
    }

    @GetMapping("/federation")
    public Mono<McpBridgeService.FederationView> federation(ServerWebExchange exchange) {
        return Mono.fromCallable(() -> bridge.federate(AuthenticatedUser.require(exchange)));
    }

    @GetMapping("/rollout")
    public Mono<List<McpBridgeService.GrayDecision>> rollout(ServerWebExchange exchange) {
        return Mono.fromCallable(() -> bridge.rollout(AuthenticatedUser.require(exchange)));
    }
}
