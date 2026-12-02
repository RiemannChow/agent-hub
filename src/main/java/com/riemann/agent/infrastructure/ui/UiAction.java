package com.riemann.agent.infrastructure.ui;

import java.util.Map;

/** A structured action emitted by an interactive A2UI card. */
public record UiAction(
        String type, String uiType, String toolName, Map<String, Object> arguments,
        String conversationId) {

    public UiAction {
        if (type == null || type.isBlank()) {
            throw new IllegalArgumentException("type must not be blank");
        }
        arguments = arguments == null ? Map.of() : Map.copyOf(arguments);
        if (arguments.size() > 24) {
            throw new IllegalArgumentException("too many action arguments");
        }
    }
}
