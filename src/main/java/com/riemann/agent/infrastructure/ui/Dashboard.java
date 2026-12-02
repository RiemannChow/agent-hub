package com.riemann.agent.infrastructure.ui;

import java.time.Instant;

/** A reusable card layout saved from an interactive answer. */
public record Dashboard(
        String id, String userId, String title, String spec, Instant createdAt) {

    public Dashboard {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("id must not be blank");
        }
        if (userId == null || userId.isBlank()) {
            throw new IllegalArgumentException("userId must not be blank");
        }
        title = title == null ? "Untitled dashboard" : title;
        spec = spec == null ? "{}" : spec;
        createdAt = createdAt == null ? Instant.now() : createdAt;
    }
}
