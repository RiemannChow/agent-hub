package com.riemann.agent.infrastructure.ui;

import java.util.Map;

/** Normalised tool call produced by a validated card action. */
public record UiActionResult(
        boolean accepted, String toolName, Map<String, Object> arguments, String message) {

    public static UiActionResult rejected(String reason) {
        return new UiActionResult(false, null, Map.of(), reason);
    }

    public UiActionResult {
        arguments = arguments == null ? Map.of() : Map.copyOf(arguments);
        message = message == null ? "" : message;
    }
}
