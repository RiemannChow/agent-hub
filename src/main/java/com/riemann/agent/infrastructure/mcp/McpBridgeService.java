package com.riemann.agent.infrastructure.mcp;

import com.riemann.agent.infrastructure.toolkit.registry.ToolDescriptor;
import com.riemann.agent.infrastructure.toolkit.registry.ToolRegistry;
import com.riemann.agent.presentation.a2a.protocol.AgentSkill;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Bidirectional bridge between the built-in tool registry and the MCP protocol.
 *
 * <p>Local tools are exposed as MCP {@code tools/list} descriptors with stable per-user canary
 * versions. External MCP servers can be registered by a user and their advertised tools are
 * folded into one federation view that is also published as A2A skills. Actual transport is a
 * separate concern: {@link ToolInvoker} is the seam where a local AgentScope call or an outbound
 * MCP {@code tools/call} is made.
 */
public class McpBridgeService {

    /** Result of dispatching one tool invocation. */
    public record Invocation(boolean ok, String text, String error) {

        public static Invocation accepted(String text) {
            return new Invocation(true, text, null);
        }

        public static Invocation rejected(String error) {
            return new Invocation(false, null, error);
        }
    }

    /** Transport seam; the default implementation only prepares the call for the agent loop. */
    @FunctionalInterface
    public interface ToolInvoker {
        Invocation invoke(String toolName, String version, Map<String, Object> arguments);
    }

    /** One user's federated tool catalogue, in both MCP and A2A shapes. */
    public record FederationView(
            List<McpToolDescriptor> tools,
            List<AgentSkill> skills,
            Map<String, String> sourceByTool) {}

    /** Transparent view of the version a user will get for a tool. */
    public record GrayDecision(String toolName, String stableVersion, String version, String rule) {}

    private final ToolRegistry toolRegistry;
    private final McpServerRegistry serverRegistry;
    private final ToolGrayPolicy gray;
    private final ToolInvoker invoker;

    public McpBridgeService(
            ToolRegistry toolRegistry,
            McpServerRegistry serverRegistry,
            ToolGrayPolicy gray,
            ToolInvoker invoker) {
        this.toolRegistry = toolRegistry;
        this.serverRegistry = serverRegistry;
        this.gray = gray;
        this.invoker = invoker;
    }

    public McpBridgeService(
            ToolRegistry toolRegistry, McpServerRegistry serverRegistry, ToolGrayPolicy gray) {
        this(
                toolRegistry,
                serverRegistry,
                gray,
                (name, version, args) ->
                        Invocation.accepted(
                                "Prepared " + name + "@" + version + " via the agent tool loop."));
    }

    /** Local tools as MCP descriptors; at most one descriptor per tool name. */
    public List<McpToolDescriptor> localTools(String userId) {
        Map<String, McpToolDescriptor> byName = new LinkedHashMap<>();
        for (ToolDescriptor descriptor : toolRegistry.list()) {
            if (descriptor.status() != ToolDescriptor.Status.ACTIVE) {
                continue;
            }
            ToolDescriptor stable = toolRegistry.resolve(descriptor.name()).orElse(descriptor);
            String version = gray.resolve(descriptor.name(), userId, stable.version());
            if (!byName.containsKey(descriptor.name())) {
                ToolDescriptor selected =
                        version.equals(stable.version())
                                ? stable
                                : toolRegistry.resolve(descriptor.name(), version).orElse(stable);
                byName.put(
                        descriptor.name(),
                        new McpToolDescriptor(
                                selected.name(),
                                selected.description(),
                                McpSchemas.forTool(selected.name()),
                                selected.version(),
                                McpToolDescriptor.SOURCE_LOCAL,
                                ""));
            }
        }
        return sorted(byName.values());
    }

    public Optional<McpToolDescriptor> localTool(String name, String userId) {
        return localTools(userId).stream().filter(tool -> tool.name().equals(name)).findFirst();
    }

    /** Tools advertised by the user's enabled external MCP servers. */
    public List<McpToolDescriptor> externalTools(String userId) {
        Map<String, McpToolDescriptor> byName = new LinkedHashMap<>();
        for (McpServerRegistration server : serverRegistry.list(userId)) {
            if (!server.enabled()) {
                continue;
            }
            for (McpToolDescriptor tool : server.tools()) {
                byName.putIfAbsent(tool.name(), normalize(tool, server.id()));
            }
        }
        return sorted(byName.values());
    }

    /** Local plus external tools, deduplicated by name with local tools taking precedence. */
    public List<McpToolDescriptor> allTools(String userId) {
        Map<String, McpToolDescriptor> byName = new LinkedHashMap<>();
        externalTools(userId).forEach(tool -> byName.put(tool.name(), tool));
        localTools(userId).forEach(tool -> byName.put(tool.name(), tool));
        return sorted(byName.values());
    }

    /** A2A-compatible view of the same catalogue, so external tools become discoverable skills. */
    public FederationView federate(String userId) {
        List<McpToolDescriptor> tools = allTools(userId);
        List<AgentSkill> skills = new ArrayList<>();
        Map<String, String> sourceByTool = new LinkedHashMap<>();
        for (McpToolDescriptor tool : tools) {
            String prefix = tool.source().equals(McpToolDescriptor.SOURCE_EXTERNAL)
                    ? "mcp-ext:" + tool.serverId() + ":"
                    : "mcp:";
            skills.add(
                    new AgentSkill(
                            prefix + tool.name(),
                            tool.name(),
                            tool.description(),
                            List.of(tool.source(), "v" + tool.version()),
                            List.of(),
                            List.of("text"),
                            List.of("text")));
            sourceByTool.put(tool.name(), tool.source());
        }
        return new FederationView(tools, List.copyOf(skills), Map.copyOf(sourceByTool));
    }

    public Invocation invoke(String name, String userId, Map<String, Object> arguments) {
        if (name == null || name.isBlank()) {
            return Invocation.rejected("tool name is required");
        }
        Optional<McpToolDescriptor> tool =
                localTool(name, userId).or(() -> externalTools(userId).stream()
                        .filter(candidate -> candidate.name().equals(name))
                        .findFirst());
        if (tool.isEmpty()) {
            return Invocation.rejected("Tool is not registered for this user: " + name);
        }
        Map<String, Object> safeArguments = arguments == null ? Map.of() : Map.copyOf(arguments);
        return invoker.invoke(name, tool.get().version(), safeArguments);
    }

    public void registerServer(McpServerRegistration registration) {
        if (registration == null) {
            throw new IllegalArgumentException("registration is required");
        }
        serverRegistry.register(registration);
    }

    public List<McpServerRegistration> servers(String userId) {
        return serverRegistry.list(userId);
    }

    public void removeServer(String id, String userId) {
        serverRegistry.remove(id, userId);
    }

    /** Replaces the tool list advertised by an external server (the MCP tools/list handshake). */
    public void advertiseTools(String id, String userId, List<McpToolDescriptor> tools) {
        McpServerRegistration server =
                serverRegistry
                        .find(id, userId)
                        .orElseThrow(() -> new IllegalArgumentException("Unknown MCP server: " + id));
        List<McpToolDescriptor> normalized =
                (tools == null ? List.<McpToolDescriptor>of() : tools).stream()
                        .map(tool -> normalize(tool, id))
                        .toList();
        serverRegistry.register(server.withTools(normalized));
    }

    public List<GrayDecision> rollout(String userId) {
        List<GrayDecision> decisions = new ArrayList<>();
        for (McpToolDescriptor tool : localTools(userId)) {
            String stable = toolRegistry.resolve(tool.name())
                    .map(ToolDescriptor::version)
                    .orElse(tool.version());
            String rule = gray.rulesFor(tool.name()).isEmpty() ? "stable" : "canary-bucket";
            decisions.add(new GrayDecision(tool.name(), stable, tool.version(), rule));
        }
        return List.copyOf(decisions);
    }

    private static McpToolDescriptor normalize(McpToolDescriptor tool, String serverId) {
        return new McpToolDescriptor(
                tool.name(),
                tool.description(),
                tool.inputSchema(),
                tool.version(),
                McpToolDescriptor.SOURCE_EXTERNAL,
                serverId);
    }

    private static List<McpToolDescriptor> sorted(java.util.Collection<McpToolDescriptor> tools) {
        return tools.stream()
                .sorted(Comparator.comparing(McpToolDescriptor::name))
                .toList();
    }
}
