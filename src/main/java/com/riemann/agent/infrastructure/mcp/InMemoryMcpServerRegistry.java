package com.riemann.agent.infrastructure.mcp;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** Thread-safe in-memory {@link McpServerRegistry}; keys are always scoped by user id. */
public class InMemoryMcpServerRegistry implements McpServerRegistry {

    private final Map<String, McpServerRegistration> registrations = new ConcurrentHashMap<>();

    @Override
    public void register(McpServerRegistration registration) {
        registrations.put(key(registration.id(), registration.userId()), registration);
    }

    @Override
    public Optional<McpServerRegistration> find(String id, String userId) {
        if (id == null || userId == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(registrations.get(key(id, userId)));
    }

    @Override
    public List<McpServerRegistration> list(String userId) {
        if (userId == null) {
            return List.of();
        }
        List<McpServerRegistration> result = new ArrayList<>();
        registrations.forEach(
                (key, value) -> {
                    if (value.userId().equals(userId)) {
                        result.add(value);
                    }
                });
        result.sort(Comparator.comparing(McpServerRegistration::id));
        return List.copyOf(result);
    }

    @Override
    public void remove(String id, String userId) {
        if (id != null && userId != null) {
            registrations.remove(key(id, userId));
        }
    }

    private static String key(String id, String userId) {
        return userId + "\u0000" + id;
    }
}
